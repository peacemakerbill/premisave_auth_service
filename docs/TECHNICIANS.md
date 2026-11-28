# Technicians

Home owners and tenants need repairs done. Technicians are people who do that work. This service owns everything about the technician as a person: the application, the approval, the public profile, skills, availability, location and ratings. Jobs, prices and payment live in the property management service, which calls this one for the technician.

**On this page**
[The flow](#the-flow) |
[Who may apply](#who-may-apply) |
[The application](#the-application) |
[Review and approval](#review-and-approval) |
[The profile](#the-profile) |
[Search](#search) |
[Ratings](#ratings) |
[Settings](#settings) |
[Endpoints](#endpoints)

## The flow

```mermaid
flowchart LR
    D["DRAFT"] -->|submit| S["SUBMITTED"]
    S -->|start review| R["IN_REVIEW"]
    S -->|ask for changes| I["INFO_REQUESTED"]
    R -->|ask for changes| I
    I -->|fix and submit| S
    R -->|approve| A["APPROVED<br/>role becomes TECHNICIAN"]
    S -->|approve| A
    R -->|reject| X["REJECTED"]
    S -->|reject| X
    D -->|withdraw| W["WITHDRAWN"]
    S -->|withdraw| W
    classDef a fill:#14493B,stroke:#E3A72F,color:#F6F1E7;
    class A a;
```

Every step is emailed to the applicant and written to the application's timeline. A rejected or withdrawn application can be followed by a new one.

## Who may apply

Only an active `CLIENT` account with a complete profile, which means a verified identity document (see [the identity check](ADMIN_AND_ACCOUNT_SECURITY.md#9-identity-document-check)). A person who is already a technician, a home owner or staff cannot apply: **an account has one role**, and an approved technician leaves the `CLIENT` role. Someone who wants to hire as well as work uses two accounts.

## The application

| Part | Rule |
| --- | --- |
| Kinds of work | One or more of the work types: plumbing, electrical, carpentry, painting and decorating, masonry and building, roofing, tiling and flooring, welding and metalwork, air conditioning and heating, appliance repair, locks and security, glass and windows, cleaning, pest control, gardening and landscaping, water tanks pumps and solar, general handyman, other |
| About | A description of skills and how they work (at least 30 characters), years of experience, an optional headline and an optional business name |
| Skills | Up to 25. Each has a name, a level (`BEGINNER`, `INTERMEDIATE`, `ADVANCED`, `EXPERT`) and optional years. Names are matched without regard to case, so adding a skill again updates its level |
| Where | A base point on the map, or a city and country, and how far they travel (`serviceRadiusKm`) |
| Rates | An optional call-out fee and hourly rate. The platform currency is used |
| Documents | Trade certificate, trade licence or registration, reference letter, photos of work (up to six), insurance or tool certificate, other. At least one proof of work is needed: a certificate, a licence, a reference letter or photos of work. Pictures and PDFs, up to `TECHNICIAN_MAX_FILE_SIZE_MB` each |
| Terms | The applicant confirms that what they wrote is true |

`GET /technician-applications/meta` sends the lists the form needs, including skill suggestions. `GET /technician-applications/mine` answers with `canApply`, the reason when it is false, and the application with `issues`, the list of what is still missing. `POST /technician-applications/mine/submit` fails with that same list when something is missing, so the form never has to repeat the rules.

Documents are kept with the same storage as the home owner documents (see [STORAGE.md](STORAGE.md)), never in the database.

## Review and approval

Everyone on staff (`ADMIN`, `OPERATIONS`, `FINANCE`, `SUPPORT`) can list applications, read them with their documents, take one for review, ask the applicant for changes and add internal notes. **Only `ADMIN`, `OPERATIONS` and `FINANCE` can approve or reject.**

`POST /staff/technician-applications/{id}/decision` takes `decision` and optional `message` (the applicant sees it) and `internalNote` (staff only):

| Decision | Needs | Result |
| --- | --- | --- |
| `START_REVIEW` | A submitted application | `IN_REVIEW`, and the caller becomes the reviewer |
| `REQUEST_INFO` | A message | `INFO_REQUESTED`. The applicant can edit and submit again |
| `REJECT` | A message, and approval rights | `REJECTED`. Emailed with the reason |
| `APPROVE` | Approval rights, and the application still complete | Creates the technician profile, sets the role to `TECHNICIAN`, ends the cached copy of the account so the change shows on the next sign in, emails the applicant |
| `NOTE` | An internal note | Adds the note and changes nothing else |

If the profile cannot be saved, the role change is undone. Approval and rejection are written to the audit trail as `TECHNICIAN_APPROVED` and `TECHNICIAN_REJECTED`. A role change shows after the person signs in again.

The role cannot be set to `TECHNICIAN` from the user list in the app. It is given by approving an application.

## The profile

A technician's profile is shown to customers. It carries the name and picture from the account, the verified identity badge, headline, description, kinds of work, skills with levels, city and country, travel distance, rates, rating, jobs completed and when they joined. **Exact coordinates are never sent to customers.** Only a distance is.

The technician changes their own profile and skills (`/technicians/me`), sets a status (`AVAILABLE`, `BUSY` or `OFFLINE`, with an optional note) and can share where they are right now. A shared location counts for three hours and is then ignored, so a forgotten switch cannot show an old position. Without it, the base address is used for distance.

## Search

`GET /technicians` lists **only active accounts with the `TECHNICIAN` role**. Query: `category`, `q` (matches name, headline, business, city, kinds of work and skills), `lat` and `lng` (the customer's place, which adds `distanceKm`), `maxKm`, `availableOnly`, `inServiceAreaOnly` (the customer is inside the technician's travel distance), `minRating`, `sort`, `page`, `size`.

`sort` is `nearest` (the default when a position is given: available first, then closest), `rating` (the default otherwise), `experience`, `jobs` or `newest`.

The property service uses the same search through `/internal/technicians` and adds how many jobs each technician has open, so it can say who is ready now.

## Ratings

A customer rates a finished and paid job once, from 1 to 5 stars with an optional comment. The property service sends the rating (`POST /internal/technicians/{userId}/ratings`) and this service keeps one rating per job, recomputes the average and the count with an aggregate, and returns them on the profile. `POST /internal/technicians/{userId}/job-completed` raises the jobs completed count. The property service calls it once for each job, and remembers that it did.

## Settings

| Variable | Default | What it does |
| --- | --- | --- |
| `TECHNICIAN_MAX_FILE_SIZE_MB` | `8` | The largest document. The server's own upload limit is 10 MB, so a value above 10 has no effect |
| `TECHNICIAN_MAX_DOCUMENTS` | `20` | Documents per application |

## Endpoints

The complete list is in [API.md](API.md#technician-applications).
