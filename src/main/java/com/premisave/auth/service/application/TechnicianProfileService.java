package com.premisave.auth.service.application;

import com.premisave.auth.dto.TechnicianDtos.AvailabilityInput;
import com.premisave.auth.dto.TechnicianDtos.LocationInput;
import com.premisave.auth.dto.TechnicianDtos.MyTechnicianView;
import com.premisave.auth.dto.TechnicianDtos.ProfileUpdate;
import com.premisave.auth.dto.TechnicianDtos.RatingInput;
import com.premisave.auth.dto.TechnicianDtos.ReviewView;
import com.premisave.auth.dto.TechnicianDtos.SkillInput;
import com.premisave.auth.dto.TechnicianDtos.TechnicianView;
import com.premisave.auth.dto.application.ApplicationDtos.PageResponse;
import com.premisave.auth.entity.TechnicianProfile;
import com.premisave.auth.entity.TechnicianRating;
import com.premisave.auth.entity.TechnicianSkill;
import com.premisave.auth.entity.User;
import com.premisave.auth.enums.AvailabilityStatus;
import com.premisave.auth.enums.Role;
import com.premisave.auth.enums.TechnicianCategory;
import com.premisave.auth.exception.ApiException;
import com.premisave.auth.repository.TechnicianProfileRepository;
import com.premisave.auth.repository.TechnicianRatingRepository;
import com.premisave.auth.repository.UserRepository;
import com.premisave.auth.technician.TechnicianMapper;
import org.bson.Document;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The technician's own profile, and finding technicians.
 *
 * Only accounts whose role is TECHNICIAN, and that are active, ever appear in a search. Customers see the city and a
 * distance, never the technician's exact coordinates.
 */
@Service
public class TechnicianProfileService {

    /** A shared live position older than this is ignored and the base location is used instead. */
    private static final Duration LIVE_LOCATION_TTL = Duration.ofHours(3);
    private static final int CANDIDATE_LIMIT = 1000;
    private static final int MAX_SKILLS = 25;

    private final TechnicianProfileRepository profiles;
    private final TechnicianRatingRepository ratings;
    private final UserRepository users;
    private final CurrentUser currentUser;
    private final MongoTemplate mongo;

    public TechnicianProfileService(TechnicianProfileRepository profiles,
                                    TechnicianRatingRepository ratings,
                                    UserRepository users,
                                    CurrentUser currentUser,
                                    MongoTemplate mongo) {
        this.profiles = profiles;
        this.ratings = ratings;
        this.users = users;
        this.currentUser = currentUser;
        this.mongo = mongo;
    }

    // ------------------------------------------------------------------
    // The technician's own profile
    // ------------------------------------------------------------------

    public MyTechnicianView me() {
        User user = requireTechnician();
        return mine(profileOf(user), user);
    }

    public MyTechnicianView update(ProfileUpdate f) {
        User user = requireTechnician();
        TechnicianProfile p = profileOf(user);
        if (f != null) {
            if (f.categories() != null) {
                if (f.categories().isEmpty()) {
                    throw ApiException.badRequest("Keep at least one kind of work.");
                }
                p.setCategories(new ArrayList<>(new LinkedHashSet<>(f.categories())));
            }
            if (f.headline() != null) {
                p.setHeadline(TechnicianApplicationService.clean(f.headline(), 80));
            }
            if (f.bio() != null) {
                String bio = TechnicianApplicationService.clean(f.bio(), 1500);
                if (bio == null || bio.length() < 30) {
                    throw ApiException.badRequest("Describe your work in at least 30 characters.");
                }
                p.setBio(bio);
            }
            if (f.businessName() != null) {
                p.setBusinessName(TechnicianApplicationService.clean(f.businessName(), 80));
            }
            if (f.yearsExperience() != null) {
                if (f.yearsExperience() < 0 || f.yearsExperience() > 70) {
                    throw ApiException.badRequest("Years of experience must be between 0 and 70.");
                }
                p.setYearsExperience(f.yearsExperience());
            }
            if (f.baseLatitude() != null || f.baseLongitude() != null) {
                p.setBaseLatitude(checkLatitude(f.baseLatitude()));
                p.setBaseLongitude(checkLongitude(f.baseLongitude()));
            }
            if (f.baseAddress() != null) {
                p.setBaseAddress(TechnicianApplicationService.clean(f.baseAddress(), 200));
            }
            if (f.city() != null) {
                p.setCity(TechnicianApplicationService.clean(f.city(), 80));
            }
            if (f.country() != null) {
                p.setCountry(TechnicianApplicationService.clean(f.country(), 80));
            }
            if (f.serviceRadiusKm() != null) {
                if (f.serviceRadiusKm() < 1 || f.serviceRadiusKm() > 500) {
                    throw ApiException.badRequest("The distance you travel must be between 1 and 500 km.");
                }
                p.setServiceRadiusKm(f.serviceRadiusKm());
            }
            if (f.callOutFee() != null) {
                p.setCallOutFee(money(f.callOutFee()));
            }
            if (f.hourlyRate() != null) {
                p.setHourlyRate(money(f.hourlyRate()));
            }
            if (f.currency() != null) {
                String c = TechnicianApplicationService.clean(f.currency(), 8);
                p.setCurrency(c == null ? null : c.toUpperCase(Locale.ROOT));
            }
        }
        return mine(profiles.save(p), user);
    }

    /** Add a skill, or change the level of one that is already listed. */
    public MyTechnicianView addSkill(SkillInput input) {
        User user = requireTechnician();
        TechnicianProfile p = profileOf(user);
        List<TechnicianSkill> cleaned = TechnicianApplicationService.cleanSkills(input == null ? List.of() : List.of(input));
        if (cleaned.isEmpty()) {
            throw ApiException.badRequest("Type the name of the skill.");
        }
        TechnicianSkill skill = cleaned.get(0);
        List<TechnicianSkill> list = new ArrayList<>(p.getSkills());
        list.removeIf(s -> s.getName().equalsIgnoreCase(skill.getName()));
        if (list.size() >= MAX_SKILLS) {
            throw ApiException.badRequest("You can list up to " + MAX_SKILLS + " skills.");
        }
        list.add(skill);
        p.setSkills(list);
        return mine(profiles.save(p), user);
    }

    public MyTechnicianView removeSkill(String name) {
        User user = requireTechnician();
        TechnicianProfile p = profileOf(user);
        List<TechnicianSkill> list = new ArrayList<>(p.getSkills());
        list.removeIf(s -> s.getName().equalsIgnoreCase(name == null ? "" : name.trim()));
        if (list.isEmpty()) {
            throw ApiException.badRequest("Keep at least one skill on your profile.");
        }
        p.setSkills(list);
        return mine(profiles.save(p), user);
    }

    public MyTechnicianView setAvailability(AvailabilityInput input) {
        User user = requireTechnician();
        if (input == null || input.status() == null) {
            throw ApiException.badRequest("Choose Available, Busy or Offline.");
        }
        TechnicianProfile p = profileOf(user);
        p.setAvailability(input.status());
        p.setAvailabilityNote(TechnicianApplicationService.clean(input.note(), 120));
        return mine(profiles.save(p), user);
    }

    /** The technician shares where they are now, so customers see who is truly near. */
    public MyTechnicianView setLocation(LocationInput input) {
        User user = requireTechnician();
        if (input == null) {
            throw ApiException.badRequest("Send your position.");
        }
        TechnicianProfile p = profileOf(user);
        p.setLastLatitude(checkLatitude(input.latitude()));
        p.setLastLongitude(checkLongitude(input.longitude()));
        p.setLastLocationAt(LocalDateTime.now());
        return mine(profiles.save(p), user);
    }

    /** Stop sharing the live position. Customers see the base location again. */
    public MyTechnicianView clearLocation() {
        User user = requireTechnician();
        TechnicianProfile p = profileOf(user);
        p.setLastLatitude(null);
        p.setLastLongitude(null);
        p.setLastLocationAt(null);
        return mine(profiles.save(p), user);
    }

    // ------------------------------------------------------------------
    // Finding technicians
    // ------------------------------------------------------------------

    /**
     * Search technicians.
     *
     * @param category  only technicians who do this kind of work
     * @param q         matches a skill, the headline, the business name or the city
     * @param lat       the customer's position, so results carry a distance and can be sorted by it
     * @param lng       the customer's position
     * @param maxKm     drop anyone farther than this from the customer
     * @param availableOnly only technicians who are Available now
     * @param inServiceAreaOnly only technicians whose own travel radius reaches the customer
     * @param minRating drop anyone rated lower than this (technicians with no rating yet are kept)
     * @param sort      nearest (default when a position is given), rating, experience, jobs or newest
     */
    public PageResponse<TechnicianView> search(TechnicianCategory category, String q, Double lat, Double lng, Double maxKm,
                                               boolean availableOnly, boolean inServiceAreaOnly, Double minRating,
                                               String sort, int page, int size) {
        List<TechnicianView> all = candidates(category, q, lat, lng, availableOnly);

        List<TechnicianView> filtered = all.stream()
                .filter(v -> maxKm == null || v.distanceKm() == null || v.distanceKm() <= maxKm)
                .filter(v -> !inServiceAreaOnly || lat == null || lng == null || v.withinServiceArea())
                .filter(v -> minRating == null || v.ratingCount() == 0 || v.ratingAverage() >= minRating)
                .collect(Collectors.toCollection(ArrayList::new));

        filtered.sort(order(sort, lat != null && lng != null));

        int safeSize = Math.max(1, Math.min(size, 50));
        int safePage = Math.max(0, page);
        int from = Math.min(filtered.size(), safePage * safeSize);
        int to = Math.min(filtered.size(), from + safeSize);
        int pages = (int) Math.ceil(filtered.size() / (double) safeSize);
        return new PageResponse<>(filtered.subList(from, to), safePage, safeSize, filtered.size(), pages);
    }

    /** Several technicians in one call, in the order asked. Unknown or non-technician ids are left out. */
    public List<TechnicianView> byIds(Collection<String> ids, Double lat, Double lng) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        List<String> wanted = ids.stream().distinct().limit(200).toList();
        Map<String, TechnicianProfile> byUser = profiles.findByUserIdIn(wanted).stream()
                .collect(Collectors.toMap(TechnicianProfile::getUserId, Function.identity(), (a, b) -> a));
        Map<String, User> accounts = users.findAllById(wanted).stream()
                .collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));
        List<TechnicianView> out = new ArrayList<>();
        for (String id : wanted) {
            TechnicianProfile p = byUser.get(id);
            User u = accounts.get(id);
            if (p == null && isListable(u)) {
                p = startFor(u);
            }
            if (p != null && isListable(u)) {
                out.add(TechnicianMapper.technician(p, u, distance(p, lat, lng)));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------
    // Also used by the property service, through the internal endpoints
    // ------------------------------------------------------------------

    public List<ReviewView> reviewsOf(String userId, int limit) {
        int safe = Math.max(1, Math.min(limit, 50));
        return ratings.findByTechnicianIdOrderByCreatedAtDesc(userId, PageRequest.of(0, safe)).stream()
                .map(r -> new ReviewView(r.getId(), r.getRaterName(), r.getStars(), r.getComment(), r.getCreatedAt()))
                .toList();
    }

    public TechnicianView viewOf(String userId, Double lat, Double lng) {
        User u = users.findById(userId).orElse(null);
        if (!isListable(u)) {
            throw ApiException.notFound("Technician not found.");
        }
        TechnicianProfile p = profiles.findByUserId(userId).orElseGet(() -> startFor(u));
        return TechnicianMapper.technician(p, u, distance(p, lat, lng));
    }

    /** Record a customer's rating of a finished job and refresh the technician's average. One rating per job. */
    public ReviewView rate(String technicianId, RatingInput input) {
        if (input == null || input.jobId() == null || input.jobId().isBlank()) {
            throw ApiException.badRequest("A rating needs the job it is for.");
        }
        if (input.stars() < 1 || input.stars() > 5) {
            throw ApiException.badRequest("Choose between 1 and 5 stars.");
        }
        if (technicianId.equals(input.raterId())) {
            throw ApiException.badRequest("You cannot rate your own work.");
        }
        User technician = users.findById(technicianId).orElseThrow(() -> ApiException.notFound("Technician not found."));
        TechnicianProfile profile = profiles.findByUserId(technicianId).orElseGet(() -> startFor(technician));
        if (ratings.existsByJobId(input.jobId())) {
            throw ApiException.conflict("This job has already been rated.");
        }
        TechnicianRating rating = new TechnicianRating();
        rating.setTechnicianId(technicianId);
        rating.setJobId(input.jobId());
        rating.setRaterId(input.raterId());
        rating.setRaterName(TechnicianApplicationService.clean(input.raterName(), 80));
        rating.setStars(input.stars());
        rating.setComment(TechnicianApplicationService.clean(input.comment(), 600));
        TechnicianRating saved;
        try {
            saved = ratings.save(rating);
        } catch (DuplicateKeyException e) {
            throw ApiException.conflict("This job has already been rated.");
        }
        refreshRating(profile.getUserId());
        return new ReviewView(saved.getId(), saved.getRaterName(), saved.getStars(), saved.getComment(), saved.getCreatedAt());
    }

    /** Count one more finished job on the technician's profile. */
    public void jobCompleted(String technicianId) {
        mongo.updateFirst(Query.query(Criteria.where("userId").is(technicianId)),
                new Update().inc("jobsCompleted", 1), TechnicianProfile.class);
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private List<TechnicianView> candidates(TechnicianCategory category, String q, Double lat, Double lng, boolean availableOnly) {
        List<Criteria> filters = new ArrayList<>();
        if (category != null) {
            filters.add(Criteria.where("categories").is(category));
        }
        if (availableOnly) {
            filters.add(Criteria.where("availability").is(AvailabilityStatus.AVAILABLE));
        } else {
            filters.add(Criteria.where("availability").ne(AvailabilityStatus.OFFLINE));
        }
        Query query = filters.isEmpty() ? new Query() : new Query(new Criteria().andOperator(filters.toArray(new Criteria[0])));
        query.limit(CANDIDATE_LIMIT);
        List<TechnicianProfile> found = mongo.find(query, TechnicianProfile.class);
        if (found.isEmpty()) {
            return List.of();
        }

        Map<String, User> accounts = users.findAllById(found.stream().map(TechnicianProfile::getUserId).toList()).stream()
                .collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));

        String needle = q == null || q.isBlank() ? null : q.trim().toLowerCase(Locale.ROOT);
        List<TechnicianView> out = new ArrayList<>();
        for (TechnicianProfile p : found) {
            User u = accounts.get(p.getUserId());
            if (!isListable(u)) {
                continue;
            }
            if (needle != null && !matches(p, u, needle)) {
                continue;
            }
            out.add(TechnicianMapper.technician(p, u, distance(p, lat, lng)));
        }
        return out;
    }

    private static boolean matches(TechnicianProfile p, User u, String needle) {
        if (contains(p.getHeadline(), needle) || contains(p.getBusinessName(), needle) || contains(p.getCity(), needle)
                || contains(TechnicianMapper.fullName(u), needle)) {
            return true;
        }
        if (p.getCategories() != null && p.getCategories().stream().anyMatch(c -> contains(c.getLabel(), needle))) {
            return true;
        }
        return p.getSkills() != null && p.getSkills().stream().anyMatch(s -> contains(s.getName(), needle));
    }

    private static boolean contains(String text, String needle) {
        return text != null && text.toLowerCase(Locale.ROOT).contains(needle);
    }

    private static Comparator<TechnicianView> order(String sort, boolean hasPosition) {
        String key = sort == null || sort.isBlank() ? (hasPosition ? "nearest" : "rating") : sort.toLowerCase(Locale.ROOT);
        Comparator<TechnicianView> byRating = Comparator
                .comparingDouble(TechnicianView::ratingAverage).reversed()
                .thenComparing(Comparator.comparingInt(TechnicianView::ratingCount).reversed())
                .thenComparing(Comparator.comparingInt(TechnicianView::jobsCompleted).reversed());
        Comparator<TechnicianView> availableFirst = Comparator.comparingInt(v -> v.availability() == AvailabilityStatus.AVAILABLE ? 0 : 1);
        return switch (key) {
            case "nearest" -> availableFirst.thenComparing(
                    Comparator.comparing(TechnicianView::distanceKm, Comparator.nullsLast(Comparator.naturalOrder()))).thenComparing(byRating);
            case "experience" -> Comparator.comparing(TechnicianView::yearsExperience, Comparator.nullsLast(Comparator.<Integer>reverseOrder()))
                    .thenComparing(byRating);
            case "jobs" -> Comparator.comparingInt(TechnicianView::jobsCompleted).reversed().thenComparing(byRating);
            case "newest" -> Comparator.comparing(TechnicianView::memberSince, Comparator.nullsLast(Comparator.<LocalDateTime>reverseOrder()))
                    .thenComparing(byRating);
            default -> availableFirst.thenComparing(byRating);
        };
    }

    /** Where the technician is for distance purposes: their live position if fresh, otherwise their base. */
    private static Double distance(TechnicianProfile p, Double lat, Double lng) {
        if (lat == null || lng == null) {
            return null;
        }
        Double tLat = p.getBaseLatitude();
        Double tLng = p.getBaseLongitude();
        boolean fresh = p.getLastLatitude() != null && p.getLastLongitude() != null && p.getLastLocationAt() != null
                && p.getLastLocationAt().isAfter(LocalDateTime.now().minus(LIVE_LOCATION_TTL));
        if (fresh) {
            tLat = p.getLastLatitude();
            tLng = p.getLastLongitude();
        }
        if (tLat == null || tLng == null) {
            return null;
        }
        return haversineKm(lat, lng, tLat, tLng);
    }

    static double haversineKm(double lat1, double lng1, double lat2, double lng2) {
        double r = 6371.0088;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * r * Math.asin(Math.min(1.0, Math.sqrt(a)));
    }

    private void refreshRating(String technicianId) {
        Aggregation aggregation = Aggregation.newAggregation(
                Aggregation.match(Criteria.where("technicianId").is(technicianId)),
                Aggregation.group().avg("stars").as("average").count().as("total"));
        Document result = mongo.aggregate(aggregation, TechnicianRating.class, Document.class).getUniqueMappedResult();
        double average = 0;
        int total = 0;
        if (result != null) {
            Number avg = result.get("average", Number.class);
            Number count = result.get("total", Number.class);
            average = avg == null ? 0 : avg.doubleValue();
            total = count == null ? 0 : count.intValue();
        }
        mongo.updateFirst(Query.query(Criteria.where("userId").is(technicianId)),
                new Update().set("ratingAverage", average).set("ratingCount", total), TechnicianProfile.class);
    }

    private User requireTechnician() {
        User user = currentUser.require();
        if (user.getRole() != Role.TECHNICIAN) {
            throw ApiException.forbidden("Only a technician can do this.");
        }
        return user;
    }

    private TechnicianProfile profileOf(User user) {
        return profiles.findByUserId(user.getId()).orElseGet(() -> startFor(user));
    }

    /**
     * A technician with no profile gets a starting one the first time it is needed. This covers accounts that became
     * technicians before profiles were made for them, so the dashboard and the job screens never fail for want of one.
     * The technician completes it from their own account. Only a technician account is given one.
     */
    private TechnicianProfile startFor(User user) {
        if (user == null || user.getId() == null || user.getRole() != Role.TECHNICIAN) {
            throw ApiException.notFound("Technician not found.");
        }
        TechnicianProfile profile = new TechnicianProfile();
        profile.setUserId(user.getId());
        profile.setCategories(new ArrayList<>(List.of(TechnicianCategory.GENERAL_HANDYMAN)));
        profile.setAvailability(AvailabilityStatus.AVAILABLE);
        profile.setCountry(user.getCountry());
        try {
            return profiles.save(profile);
        } catch (DuplicateKeyException e) {
            // Two calls arrived together and the other one made it first.
            return profiles.findByUserId(user.getId()).orElseThrow(() -> ApiException.notFound("Technician not found."));
        }
    }

    private MyTechnicianView mine(TechnicianProfile p, User user) {
        return new MyTechnicianView(TechnicianMapper.technician(p, user, null), p.getBaseLatitude(), p.getBaseLongitude(),
                p.getBaseAddress(), p.getLastLocationAt());
    }

    private static boolean isListable(User u) {
        return u != null && u.getRole() == Role.TECHNICIAN && u.isActive() && !u.isArchived();
    }

    private static Double checkLatitude(Double v) {
        if (v == null || v < -90 || v > 90) {
            throw ApiException.badRequest("That map position is not valid.");
        }
        return v;
    }

    private static Double checkLongitude(Double v) {
        if (v == null || v < -180 || v > 180) {
            throw ApiException.badRequest("That map position is not valid.");
        }
        return v;
    }

    private static BigDecimal money(BigDecimal value) {
        if (value.signum() < 0 || value.compareTo(new BigDecimal("100000000")) > 0) {
            throw ApiException.badRequest("That amount is not valid.");
        }
        return value;
    }
}
