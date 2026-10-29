# AI-Based Public Complaint Intelligence and Resolution Prioritization System

> **Current-state note — 2026-10-10.** This PRD defines the original *desktop* scope (Java Swing GUI,
> local `data/complaints.json` storage, no authentication, no database server). The delivered project
> went further: static web frontend (28 pages) + Spring Boot REST backend + MySQL persistence + real
> authentication, with a trilingual UI (English / हिन्दी / मराठी). Where this document and the code
> disagree, the code wins — see `08_FINAL_STRUCTURE_AND_WORKFLOW.md` (current architecture) and
> `09_MULTILINGUAL.md` (localization). The functional requirements below remain the agreed baseline.

## 1. Document Information

**Document Name:** Product Requirements Document
**File Name:** `01_PRD.md`
**Project Title:** AI-Based Public Complaint Intelligence and Resolution Prioritization System
**Project Type:** Academic Software Project
**Primary Language:** Java
**GUI Technology:** Java Swing
**AI:** Online AI API
**Storage:** Local file-based storage
**Target Course:** ML2303 — Object Oriented Programming

---

# 2. Project Overview

The AI-Based Public Complaint Intelligence and Resolution Prioritization System is a lightweight Java-based software application that uses Artificial Intelligence to analyze unstructured public complaints and convert them into structured, actionable information.

Users can enter complaints in natural language, such as:

> "There is a large pothole near the college gate and two bikes almost crashed yesterday."

The system sends the complaint to an AI service for analysis and extracts information such as:

* Complaint category
* Problem type
* Location
* Severity
* Urgency
* Safety risk
* Estimated affected people
* Suggested department
* Complaint summary
* Suggested action

The Java application then calculates a transparent priority score, stores the complaint, allows users to search and filter complaints, and displays the analysis through a graphical user interface.

The project is designed primarily as a Java Object-Oriented Programming project. AI is used as an intelligent analysis component rather than replacing the application's Java logic.

---

# 3. Problem Statement

Public complaints are often submitted as unstructured natural-language descriptions.

Examples include:

* "The road near the college has a huge pothole."
* "Garbage has not been collected for three days."
* "There is water leaking continuously near the market."
* "The streetlight outside the school has not been working."
* "The drainage is overflowing after the rain."

Such complaints can contain different levels of severity, urgency, safety risk, and required departmental action.

Manually organizing these complaints can be time-consuming and inconsistent.

The proposed system addresses this problem by using AI to transform unstructured complaints into structured information and using Java-based application logic to organize, prioritize, store, and display the results.

---

# 4. Proposed Solution

The system will provide a graphical interface where a user can:

1. Enter a public complaint.
2. Provide or identify the complaint location.
3. Submit the complaint for analysis.
4. Allow AI to analyze the complaint.
5. View the structured analysis.
6. Calculate a priority score.
7. Identify the suggested responsible department.
8. Save the complaint.
9. View previously submitted complaints.
10. Search and filter complaints.
11. Identify potentially related or similar complaints.
12. View basic complaint statistics through a dashboard.

The system is intended as an academic software prototype and is not a replacement for an actual government complaint-management platform.

---

# 5. Project Objectives

The primary objectives are:

1. Develop a practical Java application using Object-Oriented Programming.
2. Integrate an online AI service into a Java application.
3. Analyze natural-language public complaints automatically.
4. Convert unstructured complaint descriptions into structured information.
5. Provide a transparent complaint-prioritization mechanism.
6. Suggest the department responsible for handling a complaint.
7. Store complaint information locally.
8. Provide an easy-to-use graphical interface.
9. Demonstrate Java OOP concepts through a real-world application.
10. Create a lightweight project that can be developed, understood, demonstrated, and maintained by a student.

---

# 6. Target Users

The prototype is designed primarily for:

* Students demonstrating an AI + Java OOP project.
* Academic evaluators.
* Citizens/users entering sample public complaints.
* Demonstration users analyzing complaint data.

The project does not initially target integration with actual government systems.

---

# 7. Core Features

## 7.1 Complaint Submission

The user can enter:

* Complaint description
* Location
* Optional additional information

The system validates the input before processing it.

---

## 7.2 AI Complaint Analysis

The AI analyzes the complaint and returns structured information.

The expected analysis includes:

* Category
* Problem type
* Location
* Severity
* Urgency
* Safety risk
* Estimated affected people
* Suggested department
* Summary
* Suggested action

The AI response must follow a predefined structured format so that the Java application can process it reliably.

---

## 7.3 Complaint Classification

The system categorizes complaints into predefined categories.

Initial categories include:

* Road
* Water
* Electricity
* Waste
* Drainage
* Streetlight
* Traffic
* Public Safety
* Park
* Other

The category list may be extended later if required.

---

## 7.4 Problem-Type Identification

The system identifies the specific problem described in the complaint.

Examples:

```text
Road → Pothole
Water → Leakage
Waste → Garbage accumulation
Electricity → Power issue
Streetlight → Light not working
Drainage → Drain overflow
```

---

## 7.5 Severity Analysis

The AI provides a severity estimate on a defined scale.

Example:

```text
Severity: 8/10
```

Severity represents the seriousness of the reported issue according to the system's defined analysis criteria.

---

## 7.6 Urgency Analysis

The system identifies the urgency level.

Possible values:

* LOW
* MEDIUM
* HIGH
* CRITICAL

The urgency is based on the information contained in the complaint.

---

## 7.7 Safety-Risk Analysis

The system identifies whether the complaint describes a potential safety risk.

Example:

```text
Safety Risk: HIGH
```

This can be particularly relevant for complaints involving:

* Dangerous potholes
* Exposed electrical infrastructure
* Major drainage problems
* Unsafe public areas
* Traffic-related hazards

---

## 7.8 Department Recommendation

The system suggests the department that would normally be associated with the reported problem.

Examples:

```text
Road problem → Road Department
Water problem → Water Department
Waste problem → Waste Management Department
Streetlight problem → Electrical Department
Drainage problem → Drainage Department
```

This is a system-generated recommendation and does not represent an actual government assignment.

---

## 7.9 Priority Calculation

The system calculates a priority score using a documented rule-based model.

The initial model may consider:

* Severity
* Safety risk
* Urgency
* Estimated affected people
* Recurrence or related complaints

The exact formula will be defined in the Software Requirements and Design documents.

The resulting score may be represented as:

```text
0–39   → LOW
40–69  → MEDIUM
70–89  → HIGH
90–100 → CRITICAL
```

The score represents the prioritization model implemented by this software. It is not an objective measurement of the importance of a real-world complaint.

---

## 7.10 Similar Complaint Detection

The system can identify complaints that may describe the same or a closely related issue.

Example:

Complaint 001:

> "Large pothole near the college entrance."

Complaint 007:

> "Deep road hole beside the college gate."

The system may identify them as potentially related.

The initial implementation should remain lightweight and should not require a complex machine-learning system.

---

## 7.11 Complaint Storage

Complaint records and analysis results will be stored locally.

The initial implementation will use file-based storage rather than a database.

Possible storage format:

```text
JSON
```

This keeps the application lightweight and avoids unnecessary database infrastructure.

---

## 7.12 Complaint Search and Filtering

Users should be able to search and filter stored complaints using information such as:

* Complaint ID
* Category
* Priority
* Urgency
* Department
* Status
* Location

---

## 7.13 Complaint Dashboard

The application will provide a simple dashboard containing statistics such as:

* Total complaints
* High-priority complaints
* Critical complaints
* Open complaints
* Complaints by category
* Complaints by department

The dashboard should remain lightweight and focused on useful information.

---

# 8. Complaint Lifecycle

The initial complaint processing flow is:

```text
User enters complaint
        ↓
Input validation
        ↓
AI analysis
        ↓
Structured analysis result
        ↓
Priority calculation
        ↓
Department recommendation
        ↓
Complaint storage
        ↓
Display result
```

The system does not initially implement a real government workflow.

---

# 9. High-Level User Flow

```text
START
  ↓
Open Application
  ↓
Enter Complaint
  ↓
Enter Location
  ↓
Click "Analyze Complaint"
  ↓
Validate Input
  ↓
Send Complaint to AI
  ↓
Receive Structured AI Result
  ↓
Parse Result
  ↓
Calculate Priority
  ↓
Display Analysis
  ↓
Save Complaint
  ↓
User Can:
  ├── View Complaint
  ├── Search Complaints
  ├── Filter Complaints
  ├── View Similar Complaints
  └── View Dashboard
  ↓
END
```

---

# 10. Example Use Case

## Input

```text
Complaint:
"There is a large pothole near the college gate.
Two bikes almost crashed there yesterday."

Location:
"College Main Gate"
```

## Expected AI Analysis

```text
Category:
ROAD

Problem Type:
POTHOLE

Severity:
8/10

Urgency:
HIGH

Safety Risk:
HIGH

Affected People:
Potentially high

Department:
ROAD_DEPARTMENT

Summary:
Large pothole near the college gate creating a potential
traffic safety risk.

Suggested Action:
Inspect and repair the pothole.
```

## Expected Java Processing

The Java application then:

1. Creates a complaint object.
2. Stores the AI analysis.
3. Calculates the priority score.
4. Assigns the recommended department.
5. Displays the result.
6. Saves the record locally.

---

# 11. OOP Requirements

The project must meaningfully demonstrate Java Object-Oriented Programming.

The final implementation should include appropriate use of:

* Classes and objects
* Encapsulation
* Inheritance
* Abstraction
* Interfaces
* Polymorphism
* Exception handling
* Collections
* File I/O
* Multithreading
* Swing GUI
* Event handling
* Lambda expressions
* Stream API

OOP concepts must be used because they provide architectural or functional value. The project must not introduce artificial classes or features solely to claim that an OOP concept was used.

---

# 12. AI Requirements

AI should be used for tasks that benefit from natural-language understanding.

AI responsibilities may include:

* Complaint classification
* Problem identification
* Severity estimation
* Urgency estimation
* Safety-risk interpretation
* Summary generation
* Suggested action generation
* Department recommendation
* Identification of information from unstructured complaint text

Java responsibilities include:

* Input validation
* Application workflow
* Object management
* Priority calculation
* Storage
* Search
* Filtering
* Dashboard statistics
* GUI
* Error handling
* API communication
* Result processing

The project must not depend on AI for basic application logic that can be implemented reliably in Java.

---

# 13. Technology Constraints

The initial project must follow these constraints:

### Required

* Java
* Java Swing
* Java standard libraries where practical
* Online AI API
* Local file storage
* Object-oriented architecture

### Avoid unless explicitly required

* Spring Boot
* React
* Python
* MySQL
* PostgreSQL
* Docker
* Microservices
* Custom machine-learning model training
* Large local AI models
* Large external datasets

The project should remain lightweight and understandable.

---

# 14. Cost Requirements

The project should be designed for zero or minimal development cost.

The software itself should use freely available technologies wherever practical.

The AI component should use a currently available free-access or free-tier option where possible.

Because AI provider pricing and free-tier policies can change, the project must not assume permanent unlimited free API usage.

The AI provider must therefore be isolated behind an `AIProvider` interface so that another provider can be integrated later without redesigning the entire application.

---

# 15. Performance Requirements

The application should:

* Start quickly.
* Remain responsive during AI processing.
* Avoid freezing the Swing GUI during network requests.
* Use background processing for long-running AI/API operations.
* Handle API failures gracefully.
* Avoid unnecessary memory usage.
* Avoid unnecessarily large dependencies.

---

# 16. Usability Requirements

The GUI should be:

* Simple
* Clean
* Easy to understand
* Suitable for academic demonstration
* Easy for a first-time user
* Consistent in layout
* Clear about errors and processing states

The application should not require technical knowledge from the user.

---

# 17. Reliability Requirements

The system should handle:

* Empty input
* Invalid input
* Network failure
* AI API failure
* API rate limits
* Invalid AI response
* Missing fields in AI response
* File read errors
* File write errors
* Unexpected application errors

Errors should be communicated clearly to the user.

---

# 18. Security and Privacy Considerations

The application should avoid collecting unnecessary personal information.

The project should not require:

* User passwords
* Government identification numbers
* Financial information
* Sensitive personal data

API credentials must not be hard-coded into source code.

If an API key is required, it should be provided through an appropriate configuration mechanism.

Complaint information should be treated as application data and should not be unnecessarily exposed.

---

# 19. Project Scope

## Included in Initial Scope

* Complaint entry
* Complaint validation
* AI analysis
* Complaint classification
* Problem identification
* Severity
* Urgency
* Safety risk
* Department recommendation
* Priority calculation
* Similar complaint detection
* Local storage
* Search
* Filtering
* Basic dashboard
* Java Swing GUI
* Error handling
* Multithreaded AI processing

---

# 20. Explicitly Out of Scope

The following are intentionally excluded from the initial project:

* Real government system integration
* Real government employee accounts
* Citizen authentication
* Online complaint portals
* Payment systems
* GPS tracking
* Real-time maps
* Complex GIS systems
* Large-scale geographical clustering
* Custom machine-learning model training
* Large datasets
* Knowledge graph implementation
* Blockchain
* Mobile application
* React frontend
* Python microservice
* Cloud database
* Complex backend infrastructure
* Automated physical complaint resolution
* Automatic communication with government departments

These features may be considered future extensions but must not be added automatically.

---

# 21. Project Differentiation

The project is intended to differ from a conventional complaint-management CRUD application.

Its primary distinguishing features are:

1. Natural-language complaint understanding using AI.
2. Conversion of unstructured complaints into structured intelligence.
3. AI-assisted severity and urgency interpretation.
4. Transparent Java-based prioritization.
5. Department recommendation.
6. Potential identification of related complaints.
7. Strong integration of AI with Java OOP concepts.

The project should not claim to be a fully autonomous government decision-making system.

---

# 22. Academic Relevance

The project directly supports the ML2303 Object Oriented Programming syllabus.

It provides practical use cases for:

* Classes and objects
* Inheritance
* Polymorphism
* Interfaces
* Abstract classes
* Exception handling
* Multithreading
* File handling
* Collections
* Swing
* Event handling
* Lambda expressions
* Stream API

It also demonstrates integration of a modern external AI service with a Java application.

---

# 23. Expected Final Product

The final product should be a lightweight desktop Java application with:

```text
Main Window
    │
    ├── Submit Complaint
    │
    ├── Analyze Complaint
    │
    ├── Complaint Details
    │
    ├── Complaint History
    │
    ├── Search / Filter
    │
    └── Dashboard
```

The application should be capable of processing a complaint from entry through AI analysis, priority calculation, storage, and display without requiring unnecessary external infrastructure.

---

# 24. Success Criteria

The project will be considered successful when:

1. The application runs correctly.
2. A user can submit a complaint.
3. The complaint is analyzed using an online AI service.
4. The AI response is converted into structured Java data.
5. The system calculates a priority score.
6. A department recommendation is displayed.
7. The complaint can be saved locally.
8. Saved complaints can be retrieved.
9. Users can search/filter complaints.
10. Similar complaints can be identified using the implemented approach.
11. The GUI remains responsive during AI processing.
12. Appropriate exceptions are handled.
13. The implementation demonstrates the required Java OOP concepts.
14. The project can be explained clearly during an academic viva.
15. The project remains within the defined lightweight architecture.

---

# 25. Project Design Principle

The most important design principle is:

> **Build a small, understandable Java OOP application that uses AI meaningfully, rather than building a large AI platform.**

Every feature, library, class, and technology added to the project should be evaluated against this principle.

If a feature does not materially improve the project's core purpose, OOP demonstration, AI integration, usability, or academic value, it should not be added without explicit approval.

---

# 26. Document Dependency

This PRD is the high-level product definition.

The following documents must be created based on this PRD:

1. `02_SRS.md` — detailed software requirements
2. `03_SDD.md` — system architecture and technical design
3. `04_OOP_DESIGN.md` — Java OOP implementation design
4. `05_AI_INTEGRATION.md` — AI/API architecture
5. `06_TDD.md` — testing and verification
6. `07_PROJECT_RULES.md` — development rules and constraints

All later documents must remain consistent with this PRD.

---

# 27. Change Control

No major feature, technology, architecture change, or scope expansion should be introduced into the project without first updating the relevant documentation.

In particular, the development system must not automatically introduce:

* new frameworks,
* databases,
* programming languages,
* microservices,
* authentication systems,
* large AI models,
* or major features

unless they are explicitly approved and documented.
