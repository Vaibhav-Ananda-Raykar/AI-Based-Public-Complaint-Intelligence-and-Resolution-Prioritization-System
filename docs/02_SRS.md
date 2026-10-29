# AI-Based Public Complaint Intelligence and Resolution Prioritization System

> **Current-state note — 2026-10-10.** This SRS specifies the original *desktop* build: "a lightweight
> Java desktop application" storing complaints locally, with "No authentication … in the initial
> version". That baseline is implemented in `src/` + `test/` (plain-Java smoke suites, 431 checks).
> The delivered system additionally provides a Spring Boot REST backend, MySQL persistence, real
> authentication/session handling and a trilingual web UI — see
> `08_FINAL_STRUCTURE_AND_WORKFLOW.md`. Requirement IDs below keep their original meaning; treat
> statements about storage, authentication and GUI as the *initial* scope, not the current state.

## 1. Document Information

**Document Name:** Software Requirements Specification
**File Name:** `02_SRS.md`
**Project Title:** AI-Based Public Complaint Intelligence and Resolution Prioritization System
**Version:** 1.0
**Primary Language:** Java
**GUI:** Java Swing
**AI Integration:** Online AI API
**Storage:** Local file-based storage
**Related Document:** `01_PRD.md`

---

# 2. Purpose

This document defines the detailed functional and non-functional requirements of the AI-Based Public Complaint Intelligence and Resolution Prioritization System.

The SRS converts the high-level requirements defined in the PRD into specific, testable software requirements.

All implementation decisions should remain consistent with this document unless the SRS is explicitly updated.

---

# 3. System Scope

The system is a lightweight Java desktop application that accepts public complaints in natural language, uses an online AI service to analyze them, converts the analysis into structured Java objects, calculates a priority score, recommends a responsible department, stores complaint records locally, and provides basic search, filtering, related-complaint detection, and dashboard functionality.

The system is an academic prototype.

It does not directly communicate with actual government departments or automatically resolve real-world complaints.

---

# 4. System Users

## 4.1 General User

The general user can:

* Enter a complaint.
* Provide a location.
* Request AI analysis.
* View the analysis.
* View the calculated priority.
* Save the complaint.
* View previous complaints.
* Search complaints.
* Filter complaints.
* View dashboard statistics.

No authentication is required in the initial version.

---

# 5. System Assumptions

The system assumes:

1. The user has a Java-compatible environment.
2. The application has access to the internet when AI analysis is required.
3. The configured AI provider is available.
4. The AI provider accepts the application's request format.
5. The AI provider returns structured data in the expected format.
6. The application has permission to read and write its local data directory.
7. Complaint descriptions are provided primarily as text.
8. The user provides sufficiently meaningful complaint information for AI analysis.

---

# 6. Functional Requirements

## FR-001 — Application Startup

The system shall provide a main entry point that launches the Java Swing application.

### Expected behavior

When the application starts:

1. The main window shall be displayed.
2. Required local data resources shall be initialized.
3. The application shall be ready for complaint entry.

If initialization fails, an appropriate error message shall be displayed.

---

# 7. FR-002 — Main GUI

The system shall provide a graphical user interface using Java Swing.

The main interface shall provide access to:

* Complaint submission
* Complaint analysis
* Complaint history
* Search/filter
* Dashboard
* Complaint details

The interface shall remain simple and suitable for academic demonstration.

---

# 8. FR-003 — Complaint Input

The system shall allow the user to enter a complaint description.

### Required field

**Complaint Description**

### Optional/required contextual field

**Location**

Example:

```text
Complaint:
"There is a large pothole near the college gate."

Location:
"College Main Gate"
```

---

# 9. FR-004 — Input Validation

Before AI analysis, the system shall validate the complaint input.

The system shall reject:

* Empty complaint descriptions.
* Whitespace-only descriptions.
* Invalid or unusable input.

The system should provide a clear validation message.

Example:

```text
Please enter a complaint before analyzing.
```

The location field may be handled according to the final UI design, but the system should not silently create misleading location information.

---

# 10. FR-005 — Complaint ID Generation

Each submitted complaint shall receive a unique complaint identifier.

Example:

```text
CMP-0001
CMP-0002
CMP-0003
```

The ID shall remain associated with the complaint throughout its lifecycle.

The implementation must prevent accidental duplicate IDs.

---

# 11. FR-006 — Complaint Object Creation

After successful input validation, the application shall create a Java complaint object containing the relevant complaint information.

At minimum, the complaint object shall maintain:

* Complaint ID
* Description
* Location
* Date/time of creation
* Status
* Analysis information when available

The exact class hierarchy shall be defined in `03_SDD.md` and `04_OOP_DESIGN.md`.

---

# 12. FR-007 — AI Analysis Request

The system shall allow the user to request AI analysis of a complaint.

When the user selects the analysis action:

1. The complaint shall be validated.
2. The AI request shall be prepared.
3. The request shall be sent through the application's AI abstraction layer.
4. The response shall be received.
5. The response shall be validated.
6. The structured analysis shall be converted into Java objects.
7. The analysis shall be displayed to the user.

---

# 13. FR-008 — AI Provider Abstraction

The application shall not directly couple the complete application to a specific AI provider.

An abstraction such as an `AIProvider` interface shall be used.

Conceptually:

```text
AIProvider
     |
     └── Online AI Provider
```

The rest of the application shall communicate through the defined abstraction.

This will allow the AI provider to be replaced without redesigning the complete application.

---

# 14. FR-009 — AI Analysis Output

The AI analysis shall provide structured information.

The expected logical fields are:

```text
Category
Problem Type
Location
Severity
Urgency
Safety Risk
Affected People
Suggested Department
Summary
Suggested Action
```

The exact JSON schema shall be defined in `05_AI_INTEGRATION.md`.

---

# 15. FR-010 — Complaint Category

The system shall classify the complaint into one of the supported categories.

Initial categories:

```text
ROAD
WATER
ELECTRICITY
WASTE
DRAINAGE
STREETLIGHT
TRAFFIC
PUBLIC_SAFETY
PARK
OTHER
```

If the AI cannot confidently classify a complaint, it shall use `OTHER` rather than inventing a new category.

---

# 16. FR-011 — Problem Type

The system shall identify the primary problem described by the complaint.

Examples:

```text
ROAD → POTHOLE
WATER → LEAKAGE
WASTE → GARBAGE_ACCUMULATION
STREETLIGHT → LIGHT_NOT_WORKING
DRAINAGE → DRAIN_OVERFLOW
```

Problem types shall be represented as structured data.

---

# 17. FR-012 — Severity

The system shall store a severity value.

The initial scale shall be:

```text
1–10
```

Where:

```text
1 = very low severity
10 = extremely severe
```

The application shall validate that the received value falls within the allowed range.

If an invalid value is returned, the system shall handle the error rather than silently accepting invalid data.

---

# 18. FR-013 — Urgency

The system shall store an urgency level.

Allowed values:

```text
LOW
MEDIUM
HIGH
CRITICAL
```

Invalid values shall be handled appropriately.

---

# 19. FR-014 — Safety Risk

The system shall store a safety-risk assessment.

The implementation may use either a structured level or numerical score, but the representation must be consistent throughout the application.

The recommended initial representation is:

```text
LOW
MEDIUM
HIGH
CRITICAL
```

---

# 20. FR-015 — Estimated Affected People

The system may store an AI-generated estimate of the number or relative scale of people potentially affected by the complaint.

Because this information is often uncertain, it shall be treated as an estimate rather than verified factual data.

If a reliable numerical estimate cannot be obtained, the system shall use an appropriate fallback representation.

---

# 21. FR-016 — Department Recommendation

The system shall provide a suggested department based on the complaint analysis.

Examples:

```text
ROAD → ROAD_DEPARTMENT
WATER → WATER_DEPARTMENT
WASTE → WASTE_MANAGEMENT
ELECTRICITY → ELECTRICAL_DEPARTMENT
DRAINAGE → DRAINAGE_DEPARTMENT
STREETLIGHT → ELECTRICAL_DEPARTMENT
```

The department recommendation is a software-generated suggestion and shall not be represented as an actual government assignment.

---

# 22. FR-017 — Complaint Summary

The system shall display a concise summary generated from the complaint.

The summary should preserve the key meaning of the original complaint without introducing unsupported information.

---

# 23. FR-018 — Suggested Action

The system shall display a suggested action related to the complaint.

Example:

```text
Inspect and repair the reported pothole.
```

The suggested action is advisory and shall not be treated as an automatically authorized real-world action.

---

# 24. FR-019 — Priority Calculation

After successful AI analysis, the Java application shall calculate a complaint priority score.

The calculation shall use a documented rule-based model.

The initial model may consider:

* Severity
* Safety risk
* Urgency
* Estimated affected people
* Related/recurring complaints

The exact mathematical formula shall be defined in `03_SDD.md`.

The calculation must be performed by Java application logic rather than relying entirely on an AI-generated priority score.

---

# 25. FR-020 — Priority Score

The system shall produce a priority score in the range:

```text
0–100
```

The application shall classify the score into:

```text
0–39    LOW
40–69   MEDIUM
70–89   HIGH
90–100  CRITICAL
```

These ranges are part of the application's defined prioritization model and are not intended to represent an objective or universally accepted standard.

---

# 26. FR-021 — Complaint Status

The system shall maintain a basic complaint status.

Initial statuses:

```text
OPEN
ANALYZED
```

A later version may introduce additional workflow states if required.

The initial project should avoid implementing a complicated real-world government workflow.

---

# 27. FR-022 — Save Complaint

The user shall be able to save a complaint and its available analysis results.

The saved information should include:

* Complaint ID
* Description
* Location
* Creation time
* Category
* Problem type
* Severity
* Urgency
* Safety risk
* Affected people estimate
* Department
* Summary
* Suggested action
* Priority score
* Priority level
* Status

---

# 28. FR-023 — Local File Storage

The initial implementation shall use local file-based storage.

The preferred format is JSON.

Example:

```text
data/
    complaints.json
```

The system shall not require a database for the initial implementation.

---

# 29. FR-024 — Load Saved Complaints

When the application starts or when the user requests complaint history, the system shall be able to load previously saved complaint records.

If the data file does not exist, the application should initialize an empty complaint collection rather than treating the absence of the file as a fatal error.

---

# 30. FR-025 — File Error Handling

The system shall handle:

* Missing data file
* Invalid JSON
* Corrupted data
* Permission errors
* File read errors
* File write errors

The application shall display understandable error messages where appropriate.

---

# 31. FR-026 — Complaint History

The system shall provide a complaint-history view.

The history should display relevant information such as:

```text
ID
Category
Location
Priority
Urgency
Status
Date
```

Selecting a complaint should allow the user to view its detailed information.

---

# 32. FR-027 — Complaint Search

The system shall allow the user to search stored complaints.

The search may support:

* Complaint ID
* Description
* Location
* Category
* Department

Search behavior should be case-insensitive where practical.

---

# 33. FR-028 — Complaint Filtering

The system shall provide filtering based on useful fields.

Initial filters may include:

* Category
* Priority level
* Urgency
* Department
* Status

The filtering implementation should use Java collections and/or Stream API where appropriate.

---

# 34. FR-029 — Similar Complaint Detection

The system shall provide a mechanism for identifying potentially related complaints.

The initial implementation shall focus on lightweight detection rather than requiring a large machine-learning system.

Possible approaches include:

* AI-assisted structured comparison
* Keyword/term similarity
* Category and location comparison
* Normalized text similarity
* Other lightweight semantic techniques

The implementation must clearly distinguish:

```text
Potentially related
```

from:

```text
Confirmed duplicate
```

unless the system has sufficient evidence to make a stronger claim.

---

# 35. FR-030 — Dashboard

The system shall provide a basic dashboard.

The dashboard may display:

```text
Total Complaints
Open Complaints
High Priority Complaints
Critical Complaints
Complaints by Category
Complaints by Department
```

Dashboard values shall be calculated from the stored complaint collection.

---

# 36. FR-031 — Dashboard Updates

Dashboard statistics shall reflect the current stored complaint data.

After adding or deleting/modifying supported records, the dashboard should refresh appropriately.

---

# 37. FR-032 — GUI Responsiveness

The Swing interface shall not freeze while waiting for an AI API response.

AI/network operations shall execute using background processing or an appropriate Java concurrency mechanism.

The GUI shall provide an appropriate processing indication.

Example:

```text
Analyzing complaint...
```

---

# 38. FR-033 — AI Failure Handling

If the AI API fails, the application shall:

1. Detect the failure.
2. Stop waiting after an appropriate timeout.
3. Display a meaningful error.
4. Keep the application running.
5. Avoid corrupting existing complaint data.

The application should not crash because of a temporary AI service failure.

---

# 39. FR-034 — Invalid AI Response Handling

If the AI returns:

* Invalid JSON
* Missing fields
* Unexpected data types
* Unsupported category
* Invalid severity
* Invalid urgency
* Unexpected response structure

the application shall detect and handle the problem.

The application shall not blindly trust malformed AI output.

---

# 40. FR-035 — API Configuration

AI API configuration shall not be hard-coded into the source code.

If an API key is required, it should be supplied through an appropriate configuration mechanism such as:

```text
Environment variable
```

or a local configuration file excluded from source control.

The exact configuration method shall be defined in `05_AI_INTEGRATION.md`.

---

# 41. FR-036 — Exception Handling

The system shall use appropriate Java exception handling for:

* Invalid input
* Network failures
* API errors
* JSON parsing failures
* File errors
* Unexpected application errors

Exceptions should be handled at appropriate architectural boundaries.

---

# 42. FR-037 — Complaint Deletion

If deletion is included in the final GUI, the system shall require user confirmation before permanently removing a complaint.

Example:

```text
Are you sure you want to delete this complaint?
```

Deletion should not be implemented unless it provides useful functionality.

---

# 43. FR-038 — Complaint Detail View

The system shall provide a detailed view of an individual complaint.

The detail view should display:

```text
Complaint ID
Original Description
Location
Date
Category
Problem Type
Severity
Urgency
Safety Risk
Affected People
Department
Priority Score
Priority Level
Summary
Suggested Action
Status
Related Complaints
```

Only available fields should be displayed.

---

# 44. FR-039 — Data Consistency

The system shall maintain consistency between:

* Complaint object
* AI analysis
* Priority result
* Stored record
* GUI representation

The same complaint ID shall be used to associate related information.

---

# 45. FR-040 — Application Shutdown

The application shall close safely.

The system should not leave files in a partially written state.

If unsaved changes exist, the application may provide an appropriate warning.

---

# 46. Data Requirements

## 46.1 Complaint Data

A complaint shall logically contain:

```text
complaintId
description
location
createdAt
status
```

---

## 46.2 AI Analysis Data

AI analysis shall logically contain:

```text
category
problemType
severity
urgency
safetyRisk
affectedPeople
department
summary
suggestedAction
```

---

## 46.3 Priority Data

Priority information shall contain:

```text
priorityScore
priorityLevel
```

---

# 47. Expected AI Output Structure

The AI should return data conceptually equivalent to:

```json
{
  "category": "ROAD",
  "problem_type": "POTHOLE",
  "location": "College Main Gate",
  "severity": 8,
  "urgency": "HIGH",
  "safety_risk": "HIGH",
  "affected_people": 50,
  "department": "ROAD_DEPARTMENT",
  "summary": "Large pothole near the college gate creating a road safety risk.",
  "suggested_action": "Inspect and repair the pothole."
}
```

The exact schema, prompt, validation rules, and API communication mechanism shall be specified in `05_AI_INTEGRATION.md`.

---

# 48. Non-Functional Requirements

## NFR-001 — Usability

The application shall be simple enough for a first-time user to understand without extensive instructions.

---

## NFR-002 — Performance

Normal GUI operations should respond quickly.

Network-dependent AI operations may take longer but shall not block the GUI thread.

---

## NFR-003 — Reliability

The application shall continue operating when recoverable errors occur.

A temporary AI or file error should not cause the complete application to crash.

---

## NFR-004 — Maintainability

The system shall use a modular architecture.

AI communication, business logic, storage, priority calculation, and GUI logic should not be unnecessarily mixed together.

---

## NFR-005 — Portability

The application should run on systems supporting the selected Java version and required dependencies.

The project should avoid unnecessary platform-specific dependencies.

---

## NFR-006 — Lightweight Design

The application should minimize:

* Dependency size
* Memory requirements
* External services
* Infrastructure requirements
* Unnecessary frameworks

---

## NFR-007 — Security

API credentials must not be committed directly into source code.

The application should avoid collecting unnecessary personal information.

---

## NFR-008 — Scalability

The architecture should allow future replacement or extension of:

* AI provider
* Storage mechanism
* Priority strategy
* Complaint categories

without requiring complete application redesign.

---

## NFR-009 — Testability

Core application logic should be separated from the GUI sufficiently to allow unit testing.

Priority calculation, validation, data management, and parsing should be testable independently.

---

## NFR-010 — Explainability

The system shall be explainable during an academic demonstration.

The developer should be able to explain:

* Why each major class exists.
* Why interfaces are used.
* How inheritance is used.
* How polymorphism is used.
* How AI communication works.
* How priority is calculated.
* How data is stored.
* How multithreading prevents GUI freezing.

---

# 49. Error Messages

The application should use clear messages.

Examples:

### Empty complaint

```text
Please enter a complaint description.
```

### Network failure

```text
Unable to connect to the AI service. Please check your internet connection and try again.
```

### Invalid AI response

```text
The AI service returned an invalid response. Please try again.
```

### File error

```text
Unable to load complaint data.
```

### API configuration error

```text
AI service configuration is missing or invalid.
```

Messages should be understandable to normal users and should not expose sensitive technical information unnecessarily.

---

# 50. Constraints

The initial implementation shall follow these constraints:

1. Java shall be the primary programming language.
2. Java Swing shall be used for the desktop GUI.
3. The project shall remain lightweight.
4. Local file storage shall be used initially.
5. AI shall be accessed through an abstraction layer.
6. No custom ML training shall be required.
7. No unnecessary backend server shall be introduced.
8. No unnecessary database shall be introduced.
9. No React frontend shall be introduced.
10. No Python microservice shall be introduced.
11. No undocumented major feature shall be implemented.
12. The system shall remain understandable for an undergraduate OOP project.

---

# 51. Out-of-Scope Requirements

The following are explicitly not requirements for version 1:

* Government API integration
* Real government complaint submission
* Government employee login
* Citizen authentication
* Mobile application
* GPS tracking
* Real-time map integration
* GIS
* Payment processing
* Blockchain
* Large-scale machine learning
* Custom LLM
* Knowledge graph
* Cloud database
* Complex distributed architecture
* Automatic physical resolution
* Real-world emergency dispatch

---

# 52. Acceptance Criteria

The project shall satisfy the following acceptance criteria.

## AC-001

The application launches successfully and displays the main GUI.

## AC-002

A user can enter a complaint and location.

## AC-003

Empty complaint input is rejected.

## AC-004

A valid complaint can be sent to the configured AI service.

## AC-005

A valid AI response is converted into structured Java data.

## AC-006

The application displays category, problem type, severity, urgency, safety risk, department, summary, and suggested action.

## AC-007

Java calculates a priority score between 0 and 100.

## AC-008

The priority level is displayed correctly according to the defined thresholds.

## AC-009

The complaint can be stored locally.

## AC-010

Stored complaints can be loaded after restarting the application.

## AC-011

Users can view complaint history.

## AC-012

Users can search and filter complaints.

## AC-013

The system can identify potentially related complaints using the implemented similarity mechanism.

## AC-014

Dashboard statistics correctly reflect stored complaints.

## AC-015

The GUI remains responsive while an AI request is being processed.

## AC-016

AI/network failures are handled without crashing the application.

## AC-017

Invalid AI responses are detected and handled.

## AC-018

The project demonstrates the required Java OOP concepts in meaningful parts of the application.

---

# 53. Requirement Traceability

The major requirements map to the project objectives as follows:

| Requirement Area          | Related Objective              |
| ------------------------- | ------------------------------ |
| Complaint submission      | Practical application          |
| AI analysis               | AI integration                 |
| Classification            | Intelligent processing         |
| Severity/Urgency          | Complaint intelligence         |
| Priority calculation      | Java business logic            |
| Department recommendation | Actionable output              |
| Local storage             | File I/O                       |
| Search/filter             | Collections and Stream API     |
| GUI                       | Swing and event handling       |
| Background AI processing  | Multithreading                 |
| Interfaces/inheritance    | OOP                            |
| Exception handling        | Robust Java application        |
| Dashboard                 | Data processing                |
| Similarity detection      | Intelligent complaint grouping |

---

# 54. Requirement Change Policy

If a new feature is proposed during development:

1. Determine whether it supports the project's core objective.
2. Check whether it introduces unnecessary complexity.
3. Check whether it affects the architecture.
4. Update this SRS if the feature is approved.
5. Update the relevant SDD/OOP/AI/testing documentation.
6. Only then implement the feature.

The coding assistant must not silently expand the project scope.

---

# 55. Relationship With Other Documents

This SRS depends on:

```text
01_PRD.md
```

The following documents will depend on this SRS:

```text
03_SDD.md
04_OOP_DESIGN.md
05_AI_INTEGRATION.md
06_TDD.md
07_PROJECT_RULES.md
```

All later documents must remain consistent with the requirements defined here.

---

# 56. Final Requirement Principle

The project should prioritize:

```text
Correctness
    ↓
Understandability
    ↓
Strong Java OOP
    ↓
Meaningful AI Integration
    ↓
Reliability
    ↓
Useful Features
    ↓
Additional Complexity
```

Complexity must not be added merely to make the project appear larger.

The final system should remain a focused, functional, lightweight AI-assisted Java OOP application.
