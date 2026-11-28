package com.premisave.auth.technician;

import com.premisave.auth.dto.TechnicianDtos.ApplicationSummary;
import com.premisave.auth.dto.TechnicianDtos.ApplicationView;
import com.premisave.auth.dto.TechnicianDtos.DocumentView;
import com.premisave.auth.dto.TechnicianDtos.EventView;
import com.premisave.auth.dto.TechnicianDtos.NoteView;
import com.premisave.auth.dto.TechnicianDtos.SkillView;
import com.premisave.auth.dto.TechnicianDtos.StaffApplicationView;
import com.premisave.auth.dto.TechnicianDtos.TechnicianView;
import com.premisave.auth.entity.TechnicianApplication;
import com.premisave.auth.entity.TechnicianProfile;
import com.premisave.auth.entity.TechnicianSkill;
import com.premisave.auth.entity.User;
import com.premisave.auth.enums.AvailabilityStatus;
import com.premisave.auth.enums.SkillLevel;
import com.premisave.auth.enums.TechnicianCategory;

import java.util.Comparator;
import java.util.List;

/** Turns technician records into what the endpoints send. */
public final class TechnicianMapper {

    private TechnicianMapper() {
    }

    public static SkillView skill(TechnicianSkill s) {
        SkillLevel level = s.getLevel() == null ? SkillLevel.INTERMEDIATE : s.getLevel();
        return new SkillView(s.getName(), level, level.getLabel(), s.getYears());
    }

    public static List<SkillView> skills(List<TechnicianSkill> list) {
        return list == null ? List.of() : list.stream().map(TechnicianMapper::skill).toList();
    }

    public static ApplicationView application(TechnicianApplication a, List<String> issues) {
        return new ApplicationView(
                a.getId(),
                a.getApplicationNumber(),
                a.getStatus(),
                a.getStatus().getLabel(),
                a.getStatus().getDescription(),
                a.getStatus().getColor(),
                a.getStatus().isApplicantEditable(),
                a.getStatus().isFinalState(),
                a.getCategories() == null ? List.of() : a.getCategories(),
                skills(a.getSkills()),
                a.getHeadline(),
                a.getBio(),
                a.getYearsExperience(),
                a.getBusinessName(),
                a.getBaseLatitude(),
                a.getBaseLongitude(),
                a.getBaseAddress(),
                a.getCity(),
                a.getCountry(),
                a.getServiceRadiusKm(),
                a.getCallOutFee(),
                a.getHourlyRate(),
                a.getCurrency(),
                a.isTermsAccepted(),
                a.getDocuments() == null ? List.of() : a.getDocuments().stream()
                        .map(d -> new DocumentView(d.getId(), d.getType(), d.getType().getLabel(), d.getOriginalFileName(),
                                d.getMimeType(), d.getSizeBytes(), d.getDescription(), d.getUploadedAt())).toList(),
                a.getEvents() == null ? List.of() : a.getEvents().stream()
                        .map(e -> new EventView(e.getStatus(), e.getStatus() == null ? null : e.getStatus().getLabel(),
                                e.getMessage(), e.getActorName(), e.isByApplicant(), e.getAt()))
                        .sorted(Comparator.comparing(EventView::at).reversed()).toList(),
                a.getLatestReviewerMessage(),
                issues == null ? List.of() : issues,
                a.getSubmittedAt(),
                a.getDecidedAt(),
                a.getCreatedAt());
    }

    public static StaffApplicationView staff(TechnicianApplication a, List<String> issues) {
        return new StaffApplicationView(
                application(a, issues),
                a.getApplicantId(),
                a.getApplicantName(),
                a.getApplicantEmail(),
                a.getApplicantPhone(),
                a.getReviewerName(),
                a.getNotes() == null ? List.of() : a.getNotes().stream()
                        .map(n -> new NoteView(n.getId(), n.getAuthorName(), n.getAuthorRole(), n.getText(), n.getAt()))
                        .sorted(Comparator.comparing(NoteView::at).reversed()).toList());
    }

    public static ApplicationSummary summary(TechnicianApplication a) {
        return new ApplicationSummary(
                a.getId(),
                a.getApplicationNumber(),
                a.getStatus(),
                a.getStatus().getLabel(),
                a.getStatus().getColor(),
                a.getApplicantName(),
                a.getApplicantEmail(),
                a.getApplicantPhone(),
                a.getCity(),
                a.getCountry(),
                a.getCategories() == null ? List.of() : a.getCategories().stream().map(TechnicianCategory::getLabel).toList(),
                a.getDocuments() == null ? 0 : a.getDocuments().size(),
                a.getReviewerName(),
                a.getSubmittedAt());
    }

    /** The public view of a technician. {@code distanceKm} is null when the customer's position is not known. */
    public static TechnicianView technician(TechnicianProfile p, User user, Double distanceKm) {
        AvailabilityStatus availability = p.getAvailability() == null ? AvailabilityStatus.OFFLINE : p.getAvailability();
        boolean within = distanceKm != null && p.getServiceRadiusKm() != null && distanceKm <= p.getServiceRadiusKm();
        return new TechnicianView(
                p.getUserId(),
                user == null ? "Technician" : fullName(user),
                user == null ? null : user.getProfilePictureUrl(),
                user != null && user.isIdVerified(),
                p.getHeadline(),
                p.getBio(),
                p.getBusinessName(),
                p.getYearsExperience(),
                p.getCategories() == null ? List.of() : p.getCategories(),
                skills(p.getSkills()),
                p.getCity(),
                p.getCountry(),
                p.getServiceRadiusKm(),
                availability,
                availability.getLabel(),
                p.getAvailabilityNote(),
                p.getCallOutFee(),
                p.getHourlyRate(),
                p.getCurrency(),
                Math.round(p.getRatingAverage() * 10.0) / 10.0,
                p.getRatingCount(),
                p.getJobsCompleted(),
                distanceKm == null ? null : Math.round(distanceKm * 10.0) / 10.0,
                within,
                p.getCreatedAt());
    }

    public static String fullName(User u) {
        StringBuilder sb = new StringBuilder();
        for (String part : new String[] {u.getFirstName(), u.getMiddleName(), u.getLastName()}) {
            if (part != null && !part.isBlank()) {
                if (sb.length() > 0) {
                    sb.append(' ');
                }
                sb.append(part.trim());
            }
        }
        return sb.length() == 0 ? u.getEmail() : sb.toString();
    }
}
