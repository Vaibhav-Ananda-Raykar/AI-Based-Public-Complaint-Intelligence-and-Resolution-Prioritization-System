Next is **`03_SDD.md`**. This is the technical blueprint the coding AI should follow. It defines the architecture, packages, classes, relationships, data flow, storage, GUI, and responsibilities without prematurely adding unnecessary technologies.

> **Current-state note — 2026-10-10.** The domain design in this document (model, `AIProvider`,
> `AIAnalyzer`, `DepartmentAssigner`, `SimilarityDetector`, priority engine, validator) is
> **IMPLEMENTED** and is reused unchanged by the backend (`backend/` wraps the same plain-Java
> classes in a Spring Boot REST API). Two design decisions were superseded by the delivered system:
> **Storage** is MySQL/MariaDB (`citizen_portal`, `staff_portal`, `app_data` schemas created by
> `database/schema_setup.sql`), not a local JSON file — `storage.FileManager` and its JSON format
> survive only for the original desktop workflow; and the **GUI** is a static web frontend
> (`frontend/`, 28 pages), not Swing. See `08_FINAL_STRUCTURE_AND_WORKFLOW.md` for the architecture
> actually running and `09_MULTILINGUAL.md` for the UI language layer.

# AI-Based Public Complaint Intelligence and Resolution Prioritization System

## 1. Document Information

**Document Name:** Software Design Document
**File Name:** `03_SDD.md`
**Project Title:** AI-Based Public Complaint Intelligence and Resolution Prioritization System
**Version:** 1.0
**Primary Language:** Java
**GUI Technology:** Java Swing
**AI Integration:** Online AI API
**Storage:** Local JSON file
**Related Documents:**

* `01_PRD.md`
* `02_SRS.md`

---

# 2. Purpose

This document defines the technical architecture and software design of the AI-Based Public Complaint Intelligence and Resolution Prioritization System.

It specifies:

* System architecture
* Package structure
* Class responsibilities
* Interfaces
* Class relationships
* Data flow
* AI integration flow
* Priority calculation
* Similarity detection
* File storage
* GUI structure
* Threading model
* Error-handling architecture

The implementation must follow this design unless the document is deliberately updated.

---

# 3. Design Goals

The system shall be designed around the following goals:

1. Keep Java as the primary technology.
2. Demonstrate meaningful Object-Oriented Programming.
3. Integrate AI without making AI responsible for the entire application.
4. Keep the application lightweight.
5. Separate GUI, business logic, AI communication, and storage.
6. Make core logic testable.
7. Keep the project understandable for an undergraduate viva.
8. Avoid unnecessary frameworks and infrastructure.
9. Allow the AI provider to be replaced later.
10. Allow future extension without redesigning the entire application.

---

# 4. High-Level Architecture

The system shall use a lightweight layered architecture.

```text
┌──────────────────────────────────────────────┐
│                  GUI Layer                   │
│                Java Swing                    │
│                                              │
│ MainFrame / Panels / Dialogs                 │
└──────────────────────┬───────────────────────┘
                       │
                       ▼
┌──────────────────────────────────────────────┐
│              Service Layer                   │
│                                              │
│ ComplaintManager                             │
│ ComplaintValidator                           │
│ DepartmentAssigner                           │
│ SimilarityDetector                           │
└──────────────────────┬───────────────────────┘
                       │
             ┌─────────┴──────────┐
             ▼                    ▼
┌──────────────────────┐ ┌─────────────────────┐
│     AI Layer         │ │   Priority Layer    │
│                      │ │                     │
│ AIAnalyzer           │ │ PriorityStrategy    │
│ AIProvider           │ │ RuleBasedPriority   │
│ AIAnalysisResult     │ │ PriorityResult      │
└──────────┬───────────┘ └─────────────────────┘
           │
           ▼
┌──────────────────────────────────────────────┐
│             External AI Service              │
│                Online API                    │
└──────────────────────────────────────────────┘

                       │
                       ▼
┌──────────────────────────────────────────────┐
│              Storage Layer                   │
│                                              │
│ FileManager                                  │
│ JSON Serialization / Deserialization         │
└──────────────────────┬───────────────────────┘
                       │
                       ▼
                Local Data File
                  complaints.json
```

---

# 5. Architectural Layers

## 5.1 GUI Layer

Responsible for:

* Displaying the application.
* Collecting user input.
* Handling user actions.
* Displaying analysis results.
* Displaying errors.
* Showing complaint history.
* Showing dashboard statistics.

The GUI layer must not contain complex business logic.

---

## 5.2 Service Layer

Responsible for application-level operations.

Responsibilities include:

* Creating complaints.
* Managing complaint collections.
* Validating input.
* Requesting AI analysis.
* Coordinating priority calculation.
* Searching complaints.
* Filtering complaints.
* Detecting potentially related complaints.
* Coordinating storage.

---

## 5.3 AI Layer

Responsible only for communication with and processing of AI responses.

Components include:

* `AIProvider`
* `OnlineAIProvider`
* `AIAnalyzer`
* `AIAnalysisResult`

The AI layer must hide provider-specific implementation details from the rest of the application.

---

## 5.4 Priority Layer

Responsible for calculating the system's priority score.

The priority layer must contain deterministic Java logic.

AI may provide input values such as severity or urgency, but the final priority calculation should be performed by Java.

---

## 5.5 Storage Layer

Responsible for:

* Saving complaints.
* Loading complaints.
* Serializing data.
* Deserializing data.
* Handling file-related errors.

The rest of the application should not directly manipulate JSON files.

---

# 6. Package Structure

The recommended package structure is:

```text
src/
└── com/
    └── publiccomplaint/
        │
        ├── model/
        │   ├── Complaint.java
        │   ├── RoadComplaint.java
        │   ├── WaterComplaint.java
        │   ├── WasteComplaint.java
        │   ├── ElectricityComplaint.java
        │   ├── AIAnalysisResult.java
        │   ├── PriorityResult.java
        │   └── ComplaintStatus.java
        │
        ├── ai/
        │   ├── AIProvider.java
        │   ├── OnlineAIProvider.java
        │   ├── AIAnalyzer.java
        │   └── AIResponseParser.java
        │
        ├── priority/
        │   ├── PriorityStrategy.java
        │   └── RuleBasedPriority.java
        │
        ├── service/
        │   ├── ComplaintManager.java
        │   ├── ComplaintValidator.java
        │   ├── DepartmentAssigner.java
        │   └── SimilarityDetector.java
        │
        ├── storage/
        │   └── FileManager.java
        │
        └── gui/
            ├── MainFrame.java
            ├── ComplaintPanel.java
            ├── AnalysisPanel.java
            ├── HistoryPanel.java
            └── DashboardPanel.java
```

The exact number of classes may be reduced during implementation if a class does not provide meaningful responsibility.

The coding assistant must not create classes simply because they appear in this initial blueprint.

---

# 7. Model Layer

## 7.1 Complaint

`Complaint` is the primary domain object.

It should contain common complaint information.

### Responsibilities

* Store complaint identity.
* Store description.
* Store location.
* Store creation time.
* Store status.
* Store analysis information.
* Provide access to complaint information.

### Conceptual fields

```text
id
description
location
createdAt
status
analysisResult
priorityResult
```

`Complaint` may be abstract if the final inheritance hierarchy requires it.

---

# 8. Complaint Inheritance Hierarchy

The initial design supports complaint categories through inheritance.

```text
                 Complaint
                     ▲
        ┌────────────┼────────────┐
        │            │            │
        │            │            │
 RoadComplaint  WaterComplaint  WasteComplaint
        │
 ElectricityComplaint
```

Additional subclasses may be created if they provide meaningful behavior.

The project must avoid creating one subclass for every possible category solely to demonstrate inheritance.

A better implementation may use subclasses for categories where category-specific behavior actually exists, while using an enum/value for categories that do not require specialized behavior.

The final design must prioritize maintainability over artificial inheritance.

---

# 9. ComplaintStatus

The complaint status shall represent the basic state of a complaint.

Initial values:

```text
OPEN
ANALYZED
```

The status model should remain simple.

Additional workflow states should not be added unless required by an approved feature.

---

# 10. AIAnalysisResult

`AIAnalysisResult` represents structured information returned by the AI.

### Fields

```text
category
problemType
location
severity
urgency
safetyRisk
affectedPeople
department
summary
suggestedAction
```

This class should not directly communicate with the AI API.

It should only represent the result.

---

# 11. PriorityResult

`PriorityResult` represents the result of the Java priority calculation.

### Fields

```text
priorityScore
priorityLevel
```

The score must be represented in the range:

```text
0–100
```

The level must be:

```text
LOW
MEDIUM
HIGH
CRITICAL
```

---

# 12. AI Layer

## 12.1 AIProvider Interface

The `AIProvider` interface is responsible for abstracting the external AI service.

Conceptually:

```java
public interface AIProvider {

    String analyze(String prompt) throws AIException;
}
```

The exact method signature may be adjusted during implementation.

The interface must prevent the rest of the application from becoming dependent on one specific AI provider.

---

# 13. OnlineAIProvider

`OnlineAIProvider` implements `AIProvider`.

### Responsibilities

* Build API request.
* Send HTTP request.
* Handle authentication/configuration.
* Receive response.
* Return the raw AI response.
* Handle network/API errors.

It should not contain GUI logic.

It should not calculate complaint priority.

---

# 14. AIAnalyzer

`AIAnalyzer` coordinates AI analysis.

### Responsibilities

1. Accept a complaint.
2. Prepare the analysis prompt.
3. Call `AIProvider`.
4. Receive AI response.
5. Validate the response.
6. Convert the response into `AIAnalysisResult`.
7. Return the structured result.

Conceptually:

```text
Complaint
    ↓
AIAnalyzer
    ↓
AIProvider
    ↓
Online AI API
    ↓
Raw Response
    ↓
AIResponseParser
    ↓
AIAnalysisResult
```

---

# 15. AIResponseParser

`AIResponseParser` converts the AI's structured response into a Java object.

### Responsibilities

* Parse JSON.
* Validate required fields.
* Validate data types.
* Validate allowed values.
* Handle missing fields.
* Handle malformed responses.

The parser must not silently accept invalid AI data.

---

# 16. Priority Layer

## 16.1 PriorityStrategy Interface

The priority engine shall use an interface.

Conceptually:

```java
public interface PriorityStrategy {

    PriorityResult calculatePriority(AIAnalysisResult result);
}
```

This provides a clear example of interface-based design and polymorphism.

---

# 17. RuleBasedPriority

`RuleBasedPriority` implements `PriorityStrategy`.

It calculates the priority using deterministic Java logic.

Possible factors:

```text
Severity
Safety Risk
Urgency
Affected People
Related/Recurring Complaints
```

The exact formula must be documented before implementation.

---

# 18. Priority Calculation

The recommended initial model is:

```text
Severity              → 30%
Safety Risk           → 25%
Urgency               → 20%
Affected People       → 15%
Recurrence/Relations  → 10%
```

Each factor must be normalized into an appropriate numerical range before applying weights.

The final score shall be normalized to:

```text
0–100
```

Example:

```text
severity = 8
safety risk = HIGH
urgency = HIGH
affected people = medium/high
recurrence = low

→ calculated score
→ priority level
```

The exact normalization mechanism shall be defined during implementation and documented in the final technical design.

### 18.1 Deterministic safety floor (CMP-0914 repair)

Priority is not allowed to be the first place a credible, imminent danger is
considered. `SafetyTriage` (`src/com/publiccomplaint/safety/SafetyTriage.java`)
runs on the citizen's own text before scoring and returns `NONE`, `UNCERTAIN`
or `CONFIRMED` for two narrow, documented rule families:

```text
STRUCTURAL  a structure (bridge, flyover, building, wall, pillar, ...)
            plus collapse/failure language, severe damage in a danger
            context, or clearly unsafe movement
ELECTRICAL  an actual conductor (electric/al/ity, power line, live wire,
            exposed/overhead cable, high tension) plus a danger cue
            (shock, electrocution, fallen, water/pond, fire, spark, ...)
```

A `CONFIRMED` assessment saturates `severity=10`, `urgency=CRITICAL` and
`safety_risk=HIGH`, sets a deterministic category/department (`PUBLIC_SAFETY` /
`PUBLIC_SAFETY_DEPARTMENT` for structural, `ELECTRICITY` /
`ELECTRICAL_DEPARTMENT` for electrical) and writes a `SafetyOverride` marker.
`RuleBasedPriority` still computes the documented weighted score, then floors it
at `PriorityResult.CRITICAL_MIN` (90) when that marker is present. The floor is
one-directional (raises only), survives issue-level recalculation (the
most-serious-report comparator prefers a marker), and does not exist for ordinary
complaints. An `UNCERTAIN` structural report is not classified automatically:
it is stored unchanged and moved to `REVIEW_REQUIRED` with a separate
`review_reason`.

See `docs/14_SAFETY_TRIAGE.md` for the complete rules, the failure/contradiction
handling and the verified scenarios.

---

# 19. Priority Classification

The initial classification shall be:

```text
0–39    LOW
40–69   MEDIUM
70–89   HIGH
90–100  CRITICAL
```

These thresholds are application-defined rules.

They are not an objective standard for determining the importance of real-world public complaints.

---

# 20. Service Layer

## 20.1 ComplaintManager

`ComplaintManager` is the main application-level coordinator for complaints.

### Responsibilities

* Create complaints.
* Maintain complaint collection.
* Request analysis.
* Store analysis results.
* Calculate priority.
* Save/load complaints.
* Search complaints.
* Filter complaints.
* Provide complaint data to GUI.

It should coordinate services rather than containing every implementation detail.

---

# 21. ComplaintValidator

Responsible for validating complaint input.

### Checks

* Description is not empty.
* Description is not only whitespace.
* Input length is reasonable.
* Required fields are present.

Validation errors should be represented using appropriate exceptions or validation results.

---

# 22. DepartmentAssigner

Responsible for determining the suggested department.

A simple initial mapping may be:

```text
ROAD          → Road Department
WATER         → Water Department
ELECTRICITY   → Electrical Department
WASTE         → Waste Management
DRAINAGE      → Drainage Department
STREETLIGHT   → Electrical Department
TRAFFIC       → Traffic Department
PUBLIC_SAFETY → Public Safety Department
PARK          → Parks Department
OTHER         → General/Public Services
```

The exact labels should be consistent throughout the application.

If the AI already provides a department, Java may validate or normalize it.

The system should avoid presenting the result as an official government assignment.

---

# 23. SimilarityDetector

`SimilarityDetector` identifies potentially related complaints.

### Responsibilities

* Compare complaints.
* Identify potentially similar descriptions.
* Consider useful contextual fields such as category and location.
* Return related complaint records or similarity information.

The first implementation should remain lightweight.

It must not require a complex machine-learning infrastructure.

---

# 24. Similarity Detection Design

The initial design may combine:

```text
Text similarity
+
Category match
+
Location similarity
```

Possible text-based approaches include:

* Normalized word comparison.
* Keyword overlap.
* Token similarity.
* Simple similarity score.

If an AI-based semantic comparison is later added, it must be documented separately.

The system should use cautious language:

```text
Potentially Related
```

rather than:

```text
Confirmed Duplicate
```

unless the implementation can actually justify the stronger claim.

---

# 25. Storage Layer

## 25.1 FileManager

`FileManager` handles persistent local storage.

### Responsibilities

* Save complaints.
* Load complaints.
* Create the data file if necessary.
* Handle file errors.
* Serialize complaint objects.
* Deserialize complaint objects.

The GUI must not directly manipulate the storage file.

---

# 26. Storage Format

The preferred storage format is JSON.

Example logical structure:

```json
{
  "complaints": [
    {
      "id": "CMP-0001",
      "description": "Large pothole near the college gate.",
      "location": "College Main Gate",
      "createdAt": "2026-09-23T14:00:00",
      "status": "ANALYZED",
      "analysis": {
        "category": "ROAD",
        "problemType": "POTHOLE",
        "severity": 8,
        "urgency": "HIGH",
        "safetyRisk": "HIGH",
        "affectedPeople": 50,
        "department": "ROAD_DEPARTMENT",
        "summary": "Large pothole creating a potential road safety risk.",
        "suggestedAction": "Inspect and repair the pothole."
      },
      "priority": {
        "score": 82,
        "level": "HIGH"
      }
    }
  ]
}
```

The exact serialization structure may change slightly depending on the selected JSON library.

---

# 27. GUI Architecture

The GUI will use Java Swing.

## MainFrame

`MainFrame` is the primary application window.

It may contain navigation or tabs for:

```text
Submit Complaint
Analysis
History
Dashboard
```

---

# 28. ComplaintPanel

Responsible for complaint entry.

Components may include:

```text
Complaint description text area
Location field
Analyze button
Clear button
Status/progress indicator
```

The panel should validate input before requesting analysis.

---

# 29. AnalysisPanel

Displays the analysis result.

Example:

```text
Complaint ID: CMP-0001

Category: ROAD
Problem: POTHOLE
Location: College Main Gate

Severity: 8/10
Urgency: HIGH
Safety Risk: HIGH

Department: ROAD_DEPARTMENT

Priority Score: 82
Priority Level: HIGH

Summary:
...

Suggested Action:
...
```

---

# 30. HistoryPanel

Displays stored complaints in a table.

Suggested columns:

```text
ID
Category
Location
Priority
Urgency
Status
Date
```

Selecting a row should display the full complaint details.

---

# 31. DashboardPanel

Displays basic statistics.

Example:

```text
Total Complaints
Open Complaints
Critical Complaints
High Priority Complaints

Category Distribution
Department Distribution
```

The dashboard should calculate statistics from the current complaint collection.

---

# 32. GUI Event Handling

Swing event handling shall connect user actions to service operations.

Examples:

```text
Analyze button
      ↓
ComplaintValidator
      ↓
ComplaintManager
      ↓
AIAnalyzer
```

Search:

```text
Search field
      ↓
ComplaintManager
      ↓
Filtered results
      ↓
HistoryPanel
```

The GUI should not contain API request implementation.

---

# 33. Multithreading Design

AI requests are network operations and may take time.

The GUI thread must not be blocked.

Recommended flow:

```text
User clicks Analyze
        ↓
Validate input
        ↓
Start background task
        ↓
Disable relevant controls
        ↓
Show "Analyzing..."
        ↓
AI API request
        ↓
Parse response
        ↓
Calculate priority
        ↓
Update Swing UI
        ↓
Enable controls
```

Possible Java mechanisms:

* `SwingWorker`
* `ExecutorService`
* Appropriate Java concurrency utilities

`SwingWorker` is recommended for simple Swing background operations unless a more suitable approach is required.

---

# 34. Thread Safety

GUI components must be updated on the Swing Event Dispatch Thread.

Long-running operations must execute outside the GUI thread.

Shared complaint collections must be handled carefully if multiple background operations can access them.

The initial application should avoid unnecessary concurrency complexity.

---

# 35. Complete Complaint Processing Flow

The complete normal flow is:

```text
1. User opens application
          ↓
2. User enters complaint
          ↓
3. User enters location
          ↓
4. User clicks Analyze
          ↓
5. Input validation
          ↓
6. Complaint object created
          ↓
7. Background task started
          ↓
8. AIAnalyzer prepares prompt
          ↓
9. AIProvider sends API request
          ↓
10. AI service returns response
          ↓
11. AIResponseParser validates/parses response
          ↓
12. AIAnalysisResult created
          ↓
13. Department information normalized/validated
          ↓
14. SimilarityDetector checks related complaints
          ↓
15. PriorityStrategy calculates score
          ↓
16. Complaint status updated
          ↓
17. Complaint saved locally
          ↓
18. AnalysisPanel displays result
          ↓
19. Dashboard/history can be refreshed
```

---

# 36. Error Flow

The system should use controlled error handling.

```text
Operation
    ↓
Exception/Error
    ↓
Appropriate service layer handles it
    ↓
GUI receives meaningful error information
    ↓
User sees understandable message
```

Examples:

```text
NetworkException
JSONParseException
ValidationException
StorageException
ConfigurationException
```

The exact custom exception hierarchy should be kept small and introduced only where useful.

---

# 37. AI Failure Flow

```text
User requests analysis
        ↓
AI request
        ↓
API failure
        ↓
Catch error
        ↓
Log technical details where appropriate
        ↓
Show user-friendly message
        ↓
Keep existing data safe
        ↓
Allow retry
```

The application must not terminate because the AI service is temporarily unavailable.

---

# 38. Invalid AI Response Flow

```text
AI response
    ↓
Parser
    ↓
Validate JSON
    ↓
Validate fields
    ↓
Validate values
    ↓
Valid?
 ┌──┴──┐
Yes    No
 ↓      ↓
Create  Error
Result  handling
```

The application must never assume that external AI output is automatically correct.

---

# 39. Dependency Direction

The preferred dependency direction is:

```text
GUI
 ↓
Service
 ↓
AI / Priority / Storage
 ↓
External AI or Local Files
```

The following should be avoided:

```text
AI Layer → GUI
Storage → GUI
Model → GUI
AIProvider → MainFrame
```

Domain models should remain as independent as practical.

---

# 40. Configuration Design

AI configuration should be externalized.

The application should obtain configuration such as:

```text
API key
API endpoint
Model/provider configuration
```

from a safe configuration mechanism.

API keys must not be hard-coded into Java source files.

The exact mechanism will be defined in `05_AI_INTEGRATION.md`.

---

# 41. Dependency Management

The project should use the smallest practical number of external libraries.

Potential external dependencies may include:

* JSON parser/library
* AI/API-related library if necessary

The Java standard library should be preferred where practical.

A dependency must not be introduced merely for convenience if the same task can reasonably be performed with Java's standard APIs.

---

# 42. Logging

The application may use lightweight logging for technical diagnostics.

Logging may record:

* API failures
* Parsing failures
* Storage failures
* Unexpected exceptions

Logs should not unnecessarily record sensitive complaint information or API credentials.

The project should avoid introducing a large logging framework unless required.

---

# 43. Data Lifecycle

A complaint follows:

```text
Created
   ↓
Analyzed
   ↓
Prioritized
   ↓
Saved
   ↓
Viewed / Searched / Filtered
```

The system does not automatically claim that the complaint has been resolved.

---

# 44. Deletion Design

If deletion is implemented:

```text
User selects complaint
        ↓
Delete
        ↓
Confirmation dialog
        ↓
User confirms
        ↓
Remove from collection
        ↓
Update storage
        ↓
Refresh GUI
```

Deletion is optional and should only be included if it provides meaningful value.

---

# 45. Search Design

Search should operate on the in-memory complaint collection.

Possible searchable fields:

```text
Complaint ID
Description
Location
Category
Department
```

Search should be case-insensitive.

The implementation may use Java Streams where appropriate.

---

# 46. Filter Design

Filters may be applied using:

```text
Category
Priority Level
Urgency
Department
Status
```

Multiple filters may be combined.

Example:

```text
Category = ROAD
Priority = HIGH
```

should return only complaints matching both conditions.

---

# 47. Dashboard Data Flow

```text
ComplaintManager
       ↓
Complaint Collection
       ↓
Dashboard calculations
       ↓
DashboardPanel
```

The dashboard must calculate statistics from actual application data rather than maintaining independent duplicate counters wherever possible.

---

# 48. Main Application Flow

`Main.java` shall:

1. Initialize required application components.
2. Initialize storage.
3. Initialize the AI provider.
4. Initialize services.
5. Launch the Swing interface.

The `Main` class should not contain business logic.

Conceptually:

```text
Main
 ↓
Application initialization
 ↓
Service creation
 ↓
GUI creation
 ↓
Application start
```

---

# 49. Dependency Injection Approach

The project does not require a dependency-injection framework.

Dependencies can be provided through constructors.

Example:

```text
ComplaintManager(
    AIAnalyzer,
    PriorityStrategy,
    FileManager,
    SimilarityDetector
)
```

This provides loose coupling without introducing Spring or another framework.

---

# 50. Example Object Relationship

```text
MainFrame
    |
    v
ComplaintManager
    |
    ├──────────────→ AIAnalyzer
    │                    |
    │                    v
    │                AIProvider
    │                    |
    │                    v
    │               Online AI API
    |
    ├──────────────→ PriorityStrategy
    │                    |
    │                    v
    │              RuleBasedPriority
    |
    ├──────────────→ SimilarityDetector
    |
    └──────────────→ FileManager
                         |
                         v
                  complaints.json
```

---

# 51. Design Principles

The implementation should follow these principles:

## Single Responsibility

Each class should have one clear primary responsibility.

## Encapsulation

Internal data should be protected through appropriate access control.

## Abstraction

Interfaces should be used where they provide meaningful flexibility.

## Loose Coupling

Components should depend on abstractions where appropriate.

## High Cohesion

Related responsibilities should remain together.

## Reusability

Services and models should be reusable independently of the GUI where practical.

## Simplicity

Do not introduce architecture that is unnecessary for the project's scale.

---

# 52. Anti-Overengineering Rules

The following architectural additions are prohibited unless explicitly approved:

* Spring Boot
* React
* Python microservices
* Microservice architecture
* MySQL/PostgreSQL
* Docker
* Kubernetes
* Cloud infrastructure
* Authentication systems
* Large ML frameworks
* Custom LLM training
* Complex distributed processing
* Blockchain
* Knowledge graphs
* GIS systems

The project is intentionally designed as a lightweight desktop application.

---

# 53. Extensibility

The architecture should allow future additions such as:

* Additional AI providers
* Additional complaint categories
* Additional priority strategies
* Database storage
* Improved similarity detection
* Additional dashboard analytics
* Additional GUI features

These are future possibilities, not requirements for the current implementation.

---

# 54. Design-to-Syllabus Mapping

| Design Component                  | OOP Concept           |
| --------------------------------- | --------------------- |
| Complaint                         | Class/Object          |
| Complaint subclasses              | Inheritance           |
| Complaint abstraction             | Abstraction           |
| AIProvider                        | Interface             |
| PriorityStrategy                  | Interface             |
| Multiple strategy implementations | Polymorphism          |
| Private model fields              | Encapsulation         |
| AI/API errors                     | Exception handling    |
| Complaint collections             | Collections Framework |
| JSON persistence                  | File I/O              |
| Background AI request             | Multithreading        |
| Swing panels                      | GUI                   |
| Button listeners                  | Event handling        |
| Stream-based search/filter        | Stream API            |
| Lambda event/filter operations    | Lambda expressions    |

---

# 55. Design Constraints

The implementation must:

1. Use Java as the primary language.
2. Use Java Swing for the GUI.
3. Keep the architecture lightweight.
4. Use local storage initially.
5. Isolate AI communication behind `AIProvider`.
6. Keep priority calculation in Java.
7. Keep the GUI independent of API implementation.
8. Prevent GUI freezing during network operations.
9. Validate external AI responses.
10. Handle external-service failures.
11. Avoid unnecessary dependencies.
12. Avoid undocumented functionality.

---

# 56. Design Verification Checklist

Before implementation is considered complete, verify:

* [ ] GUI layer does not contain business logic.
* [ ] AI communication is isolated.
* [ ] AI provider is accessed through an interface.
* [ ] Priority calculation is performed by Java.
* [ ] Storage is isolated from GUI.
* [ ] Complaint data has a clear model.
* [ ] Search/filter logic is separated from presentation.
* [ ] AI requests do not block the Swing UI.
* [ ] AI responses are validated.
* [ ] API failures are handled.
* [ ] File failures are handled.
* [ ] API credentials are not hard-coded.
* [ ] No unnecessary framework has been introduced.
* [ ] OOP concepts are used meaningfully.
* [ ] The architecture remains understandable.

---

# 57. Implementation Order

The recommended implementation order is:

```text
Phase 1
Project setup
    ↓
Phase 2
Model classes
    ↓
Phase 3
Complaint validation and management
    ↓
Phase 4
Local file storage
    ↓
Phase 5
Priority engine
    ↓
Phase 6
Basic Swing GUI
    ↓
Phase 7
AI abstraction
    ↓
Phase 8
Online AI integration
    ↓
Phase 9
AI response parsing/validation
    ↓
Phase 10
Multithreaded AI processing
    ↓
Phase 11
Search/filter
    ↓
Phase 12
Similarity detection
    ↓
Phase 13
Dashboard
    ↓
Phase 14
Testing and refinement
```

Each phase should compile and be tested before proceeding to the next major phase.

---

# 58. Final Architecture Principle

The final architecture must preserve this core structure:

```text
                    ┌───────────────┐
                    │  Swing GUI    │
                    └───────┬───────┘
                            │
                            ▼
                    ┌───────────────┐
                    │   Services    │
                    └───┬───────┬───┘
                        │       │
              ┌─────────┘       └─────────┐
              ▼                           ▼
       ┌─────────────┐             ┌─────────────┐
       │ AI Layer    │             │Priority     │
       │             │             │Layer        │
       └──────┬──────┘             └─────────────┘
              │
              ▼
       ┌─────────────┐
       │ Online AI   │
       └─────────────┘

                        │
                        ▼
                 ┌─────────────┐
                 │ File Storage│
                 └─────────────┘
```

The system must remain a **Java OOP application with AI integration**, not become a collection of unrelated technologies.

The architecture should be expanded only when a demonstrated requirement justifies the additional complexity.

