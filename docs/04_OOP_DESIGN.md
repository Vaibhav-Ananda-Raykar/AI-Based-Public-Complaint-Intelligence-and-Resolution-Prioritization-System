# 04 — OOP DESIGN DOCUMENT

> **Current-state note — 2026-10-10.** The class model, responsibilities and interfaces described
> here are **IMPLEMENTED** in `src/com/publiccomplaint/**` and verified by the plain-Java smoke
> suites in `test/` (12 suites, 431 checks, 0 failures). The classes are reused as-is by the Spring
> Boot backend in `backend/` (REST controllers + repositories layered over the same model, AI,
> priority and service classes). Two statements in this document describe the *initial* scope and no
> longer match the delivered system: storage is MySQL/MariaDB rather than the local JSON file, and
> the UI is a static web frontend rather than Java Swing. See
> `08_FINAL_STRUCTURE_AND_WORKFLOW.md`.

## AI-Based Public Complaint Intelligence and Resolution Prioritization System

**Document:** OOP Design
**File:** `04_OOP_DESIGN.md`
**Language:** Java
**GUI:** Java Swing
**AI:** Online AI API through an abstraction layer
**Storage:** Local JSON file
**Course:** ML2303 — Object Oriented Programming

---

# 1. Purpose

This document defines how Object-Oriented Programming concepts are applied in the project.

The project must not use OOP concepts artificially just to satisfy academic requirements.

Every major OOP concept must have a meaningful role in the application.

The implementation should demonstrate:

* Classes and objects
* Encapsulation
* Inheritance
* Abstraction
* Interfaces
* Polymorphism
* Exception handling
* Inner/anonymous classes where naturally useful
* Multithreading
* File I/O
* Collection Framework
* Swing GUI
* Event handling
* Lambda expressions
* Stream API

The primary purpose is to create a maintainable Java application while clearly demonstrating the concepts taught in ML2303.

---

# 2. OOP Design Principles

The implementation must follow these principles:

1. Java must remain the primary implementation language.
2. OOP concepts must solve actual project problems.
3. Do not create unnecessary classes only to demonstrate inheritance.
4. Do not create unnecessary interfaces.
5. Keep responsibilities separated.
6. Keep classes small and understandable.
7. Prefer composition when inheritance does not provide a genuine relationship.
8. GUI code must not contain all business logic.
9. AI communication must be isolated from the rest of the application.
10. Priority calculation must be independent of the GUI.
11. Storage logic must be independent of the GUI.
12. External AI failure must not crash the application.
13. The application must remain understandable to a student explaining it in a viva.

---

# 3. Main OOP Architecture

The main object relationships are:

```text
                         ┌──────────────────────┐
                         │      Complaint       │
                         │      (abstract)      │
                         └──────────┬───────────┘
                                    │
                   ┌────────────────┼────────────────┐
                   │                │                │
                   ▼                ▼                ▼
             RoadComplaint    WaterComplaint    WasteComplaint
                                                     │
                                             Other subclasses
                                             only when useful


┌──────────────────┐
│   AIProvider     │  <<interface>>
└────────┬─────────┘
         │
         ▼
┌──────────────────┐
│ OnlineAIProvider │
└──────────────────┘


┌──────────────────────┐
│  PriorityStrategy    │  <<interface>>
└──────────┬───────────┘
           │
           ▼
┌──────────────────────┐
│  RuleBasedPriority   │
└──────────────────────┘


┌──────────────────────┐
│  ComplaintManager    │
└───────┬──────────────┘
        │
        ├──────────────► AIAnalyzer
        │
        ├──────────────► PriorityStrategy
        │
        ├──────────────► SimilarityDetector
        │
        └──────────────► FileManager


┌──────────────────────┐
│      MainFrame       │
└──────────┬───────────┘
           │
           ├── ComplaintPanel
           ├── AnalysisPanel
           ├── HistoryPanel
           └── DashboardPanel
```

---

# 4. Class and Package Structure

Recommended structure:

```text
src/
└── com/publiccomplaint/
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

The coding AI may reduce the number of classes if a class provides no meaningful responsibility.

---

# 5. Class and Object Concept

## 5.1 Purpose

The project represents real-world entities as Java objects.

The most important object is:

```text
Complaint
```

Each submitted complaint becomes an object.

Example:

```java
Complaint complaint = new RoadComplaint(
    "C001",
    "There is a huge pothole near the college gate."
);
```

The object stores the complaint's information and analysis results.

---

# 6. Complaint Class

Recommended conceptual structure:

```java
public abstract class Complaint {

    private String id;
    private String description;
    private String location;
    private String category;
    private String problemType;
    private int severity;
    private String urgency;
    private String safetyRisk;
    private int affectedPeople;
    private String department;
    private String summary;
    private String suggestedAction;
    private ComplaintStatus status;

    // constructors
    // getters
    // setters
}
```

The exact fields may be adjusted during implementation if the SRS requires it.

---

# 7. Encapsulation

Encapsulation must be used throughout the model layer.

Fields should normally be:

```java
private
```

External classes should interact through methods such as:

```java
getDescription()
setDescription()
getSeverity()
setSeverity()
getCategory()
setCategory()
```

Example:

```java
private int severity;

public int getSeverity() {
    return severity;
}

public void setSeverity(int severity) {
    if (severity < 1 || severity > 10) {
        throw new IllegalArgumentException(
            "Severity must be between 1 and 10."
        );
    }

    this.severity = severity;
}
```

## Why encapsulation is useful here

Without encapsulation, any class could directly modify complaint data.

With encapsulation:

```text
GUI
 ↓
Complaint method
 ↓
Validation
 ↓
Valid state
```

This prevents invalid object states.

---

# 8. Inheritance

Inheritance should represent a genuine "is-a" relationship.

For example:

```text
Complaint
   │
   ├── RoadComplaint
   ├── WaterComplaint
   ├── WasteComplaint
   └── ElectricityComplaint
```

Example:

```java
public class RoadComplaint extends Complaint {

    public RoadComplaint(String id, String description) {
        super(id, description);
    }
}
```

The subclasses should not contain meaningless duplicate code.

They should only contain additional behavior/data when that behavior is genuinely different.

---

# 9. Important Inheritance Rule

Do NOT create one subclass for every AI category simply to demonstrate inheritance.

For example, creating:

```text
RoadComplaint
WaterComplaint
ElectricityComplaint
WasteComplaint
DrainageComplaint
StreetlightComplaint
TrafficComplaint
ParkComplaint
PublicSafetyComplaint
OtherComplaint
```

is unnecessary if all classes behave identically.

The implementation may initially use a smaller number of meaningful subclasses.

If the category-specific classes do not need different behavior, a simpler model using a `category` field is acceptable.

Academic OOP quality is more important than the number of subclasses.

---

# 10. Abstraction

`Complaint` can be an abstract class because it represents a general complaint rather than a specific complaint type.

```java
public abstract class Complaint {
    ...
}
```

The application works with the abstraction:

```java
Complaint complaint;
```

while the actual object may be:

```java
RoadComplaint
```

This separates the common complaint structure from specialized complaint types.

---

# 11. AIProvider Interface

The project must use an interface for AI communication.

```java
public interface AIProvider {

    String analyzeComplaint(String complaintText)
            throws AIException;
}
```

The main implementation:

```java
public class OnlineAIProvider implements AIProvider {
    ...
}
```

This creates an abstraction between the application and the external AI service.

---

# 12. Why AIProvider Must Be an Interface

The rest of the application should not depend directly on one specific AI service.

Instead:

```text
ComplaintManager
       ↓
   AIAnalyzer
       ↓
   AIProvider
       ↓
OnlineAIProvider
       ↓
External AI API
```

This allows the provider to be changed without rewriting the entire application.

For example:

```text
OnlineAIProvider
FutureLocalAIProvider
MockAIProvider
```

could all implement:

```java
AIProvider
```

A mock provider is especially useful during testing because tests should not depend on an internet connection or API quota.

---

# 13. Polymorphism

Polymorphism occurs when a common interface/reference is used while the actual implementation can vary.

Example:

```java
AIProvider provider = new OnlineAIProvider();
```

Later:

```java
AIProvider provider = new MockAIProvider();
```

The `AIAnalyzer` does not need to know which implementation is being used.

It simply calls:

```java
provider.analyzeComplaint(text);
```

The appropriate implementation executes at runtime.

---

# 14. PriorityStrategy Interface

Priority calculation should also use an interface.

```java
public interface PriorityStrategy {

    PriorityResult calculatePriority(
        AIAnalysisResult analysis
    );
}
```

Current implementation:

```java
public class RuleBasedPriority
        implements PriorityStrategy {

    @Override
    public PriorityResult calculatePriority(
            AIAnalysisResult analysis) {

        // calculate priority
    }
}
```

This demonstrates interface-based abstraction and polymorphism without introducing unnecessary complexity.

---

# 15. Priority Calculation Responsibility

The AI should not directly determine the final priority score.

The architecture should be:

```text
Complaint
   ↓
AI
   ↓
AIAnalysisResult
   ↓
RuleBasedPriority
   ↓
PriorityResult
```

The AI provides analysis inputs such as:

* Severity
* Urgency
* Safety risk
* Affected people

Java applies the documented priority formula.

This makes the calculation transparent and reproducible.

---

# 16. Priority Model

The current priority strategy uses:

```text
Severity          = 30%
Safety Risk       = 25%
Urgency           = 20%
Affected People   = 15%
Relations         = 10%
```

The final score is normalized to:

```text
0–100
```

Classification:

```text
0–39    LOW
40–69   MEDIUM
70–89   HIGH
90–100  CRITICAL
```

These thresholds are application-defined rules.

They must not be presented as an official government standard.

---

# 17. AIAnalysisResult

AI output should be represented by a dedicated Java object.

Example:

```java
public class AIAnalysisResult {

    private String category;
    private String problemType;
    private String location;
    private int severity;
    private String urgency;
    private String safetyRisk;
    private int affectedPeople;
    private String department;
    private String summary;
    private String suggestedAction;

    // constructors
    // getters
    // setters
}
```

This object separates:

```text
Raw AI response
```

from:

```text
Validated Java data
```

---

# 18. AIResponseParser

The parser converts structured JSON returned by the AI into:

```java
AIAnalysisResult
```

Flow:

```text
AI API
  ↓
JSON String
  ↓
AIResponseParser
  ↓
AIAnalysisResult
```

The parser must validate required fields and ranges.

For example:

```text
severity = 8       valid
severity = 15      invalid
severity = "high"  invalid
```

Invalid AI output must not silently enter the application.

---

# 19. Exception Handling

Exception handling is required because several operations can fail.

Potential failure points:

```text
User input
     ↓
Validation error

AI API
     ↓
Network/API error

AI response
     ↓
Invalid JSON/schema

File storage
     ↓
Read/write error
```

The program must handle these failures gracefully.

---

# 20. Recommended Exception Types

Use only meaningful custom exceptions.

Possible exceptions:

```java
AIException
StorageException
ValidationException
AIResponseException
```

Do not create dozens of custom exception classes.

Example:

```java
public class AIException extends Exception {

    public AIException(String message) {
        super(message);
    }

    public AIException(String message, Throwable cause) {
        super(message, cause);
    }
}
```

---

# 21. Exception Handling Flow

Example:

```java
try {

    String response =
        aiProvider.analyzeComplaint(description);

    AIAnalysisResult result =
        parser.parse(response);

} catch (AIException e) {

    showError("Unable to contact AI service.");

} catch (AIResponseException e) {

    showError("AI returned an invalid response.");

} catch (Exception e) {

    showError("An unexpected error occurred.");
}
```

The GUI must show understandable messages rather than stack traces to normal users.

Detailed exceptions may still be logged for debugging.

---

# 22. Multithreading

AI requests may take several seconds because they involve network communication.

The Swing Event Dispatch Thread must not be blocked while waiting for the AI.

Incorrect:

```text
Button click
   ↓
API request
   ↓
wait...
   ↓
wait...
   ↓
GUI freezes
```

Correct:

```text
Button click
   ↓
SwingWorker/background task
   ↓
AI request
   ↓
Result
   ↓
Swing UI update
```

---

# 23. SwingWorker

`SwingWorker` is recommended for background AI requests.

Conceptual example:

```java
SwingWorker<AIAnalysisResult, Void> worker =
    new SwingWorker<>() {

        @Override
        protected AIAnalysisResult doInBackground()
                throws Exception {

            return aiAnalyzer.analyze(description);
        }

        @Override
        protected void done() {

            // update Swing components
        }
    };

worker.execute();
```

This is also a natural example of an anonymous inner class.

---

# 24. Inner / Anonymous Class

The project does not need artificial named inner classes.

A natural use is the anonymous `SwingWorker` implementation used for background processing.

Example:

```java
new SwingWorker<>() {
    @Override
    protected AIAnalysisResult doInBackground() {
        ...
    }
};
```

This demonstrates the concept while solving a real GUI responsiveness problem.

If a normal lambda can perform the task more clearly, use a lambda instead.

---

# 25. Swing GUI and Event Handling

The GUI is implemented using Java Swing.

Main components:

```text
MainFrame
   │
   ├── ComplaintPanel
   ├── AnalysisPanel
   ├── HistoryPanel
   └── DashboardPanel
```

Examples of GUI events:

```text
Submit Complaint
Analyze Complaint
Save Complaint
Search
Filter
Refresh
Delete
Clear
```

Each event should invoke an appropriate service or manager method.

The GUI should not directly implement:

* AI API communication
* Priority formulas
* JSON storage
* Similarity algorithms

---

# 26. Lambda Expressions

Java lambda expressions should be used where they make event handling or collection processing clearer.

Example:

```java
analyzeButton.addActionListener(
    e -> analyzeComplaint()
);
```

Another example:

```java
clearButton.addActionListener(
    e -> clearForm()
);
```

Lambdas should not be used unnecessarily.

---

# 27. Collection Framework

The application needs collections to manage complaints.

Example:

```java
private List<Complaint> complaints;
```

A list can store all complaints loaded from local storage.

Example:

```java
List<Complaint> complaints =
    new ArrayList<>();
```

Other collections may be used when justified.

Examples:

```text
List<Complaint>
Map<String, Complaint>
Set<String>
```

Do not use a complex collection when a simple `List` is sufficient.

---

# 28. Stream API

The Stream API can simplify searching, filtering, and dashboard calculations.

Example:

```java
List<Complaint> highPriority =
    complaints.stream()
        .filter(c -> c.getPriorityScore() >= 70)
        .toList();
```

Category filtering:

```java
List<Complaint> roadComplaints =
    complaints.stream()
        .filter(c -> "ROAD".equals(c.getCategory()))
        .toList();
```

Counting complaints:

```java
long count = complaints.stream()
    .filter(c -> "HIGH".equals(c.getUrgency()))
    .count();
```

Streams should be used where they improve readability.

Do not replace simple loops with complicated streams merely to demonstrate the syllabus.

---

# 29. File I/O

Complaint data must be stored locally.

Recommended storage:

```text
data/complaints.json
```

`FileManager` is responsible for:

```text
Save complaints
Load complaints
Update stored data
Handle file errors
```

The GUI must not directly manipulate the file.

Architecture:

```text
GUI
 ↓
ComplaintManager
 ↓
FileManager
 ↓
complaints.json
```

This demonstrates Java file handling while keeping responsibilities separated.

---

# 30. Storage Encapsulation

`FileManager` should hide the implementation details of storage.

For example:

```java
public class FileManager {

    public void saveComplaints(
        List<Complaint> complaints
    ) throws StorageException {
        ...
    }

    public List<Complaint> loadComplaints()
            throws StorageException {
        ...
    }
}
```

The rest of the application should not need to know:

* file paths
* JSON serialization details
* file creation logic
* parsing implementation

---

# 31. ComplaintManager

`ComplaintManager` acts as the main application service.

Responsibilities:

```text
Create complaint
Validate complaint
Request AI analysis
Apply priority strategy
Save complaint
Load complaints
Search complaints
Filter complaints
Find related complaints
```

It coordinates other objects rather than performing every operation itself.

Conceptually:

```text
ComplaintManager
      │
      ├── ComplaintValidator
      ├── AIAnalyzer
      ├── PriorityStrategy
      ├── SimilarityDetector
      └── FileManager
```

---

# 32. AIAnalyzer

`AIAnalyzer` coordinates AI analysis.

It should not contain GUI code.

Conceptual responsibility:

```java
public class AIAnalyzer {

    private AIProvider provider;
    private AIResponseParser parser;

    public AIAnalysisResult analyze(
            String complaintText)
            throws AIException {
        ...
    }
}
```

Flow:

```text
ComplaintManager
       ↓
AIAnalyzer
       ↓
AIProvider
       ↓
OnlineAIProvider
       ↓
AI API
       ↓
JSON
       ↓
AIResponseParser
       ↓
AIAnalysisResult
```

---

# 33. DepartmentAssigner

The AI may suggest a department based on the complaint.

`DepartmentAssigner` may validate or normalize the department value.

Example:

```text
ROAD              → ROAD_DEPARTMENT
WATER             → WATER_DEPARTMENT
ELECTRICITY       → ELECTRICITY_DEPARTMENT
WASTE             → WASTE_DEPARTMENT
```

If the AI response contains an unsupported value, Java should normalize it or use a safe fallback.

---

# 34. SimilarityDetector

The application may identify potentially related complaints.

Example:

```text
Complaint A:
"Large pothole near college gate."

Complaint B:
"Deep pothole outside college entrance."
```

The system may indicate:

```text
Potentially related complaint
```

It must not claim that two complaints are confirmed duplicates unless the implementation provides sufficient evidence.

Possible initial implementation:

```text
Normalize text
   ↓
Tokenize
   ↓
Remove common words
   ↓
Compare important terms
   ↓
Calculate similarity
   ↓
Show potentially related complaints
```

AI may optionally assist, but a lightweight deterministic implementation is preferred for the initial version.

---

# 35. Dependency Injection

Dependencies should preferably be supplied to classes instead of creating everything internally.

Example:

```java
AIProvider provider =
    new OnlineAIProvider();

AIAnalyzer analyzer =
    new AIAnalyzer(provider, parser);

PriorityStrategy priorityStrategy =
    new RuleBasedPriority();

ComplaintManager manager =
    new ComplaintManager(
        analyzer,
        priorityStrategy,
        fileManager
    );
```

This makes the classes easier to test and demonstrates good object-oriented design.

---

# 36. Complete Object Interaction

The complete complaint flow is:

```text
User
 ↓
Swing GUI
 ↓
ComplaintManager
 ↓
ComplaintValidator
 ↓
Complaint object
 ↓
AIAnalyzer
 ↓
AIProvider
 ↓
Online AI API
 ↓
AIResponseParser
 ↓
AIAnalysisResult
 ↓
PriorityStrategy
 ↓
PriorityResult
 ↓
Complaint updated
 ↓
SimilarityDetector
 ↓
FileManager
 ↓
Local JSON
 ↓
GUI displays result
```

---

# 37. OOP Concept Mapping

| OOP / Java Concept    | Main Project Usage                                 |
| --------------------- | -------------------------------------------------- |
| Class                 | Complaint, AIAnalyzer, FileManager, PriorityResult |
| Object                | Individual complaint and analysis objects          |
| Encapsulation         | Private model fields with controlled methods       |
| Constructor           | Initialize complaint and service objects           |
| Inheritance           | Meaningful complaint subclasses                    |
| Abstraction           | Abstract Complaint and service abstractions        |
| Interface             | AIProvider and PriorityStrategy                    |
| Polymorphism          | Different AI providers / priority strategies       |
| Exception Handling    | API, validation, JSON, and file failures           |
| Inner/Anonymous Class | SwingWorker background task                        |
| Multithreading        | Background AI/network operation                    |
| File I/O              | Local complaint persistence                        |
| Collections           | List of complaints and related collections         |
| Swing                 | Desktop GUI                                        |
| Event Handling        | Button/form actions                                |
| Lambda                | Swing listeners and collection operations          |
| Stream API            | Search, filtering, counting, dashboard operations  |

---

# 38. Recommended Class Responsibility Table

| Class                  | Main Responsibility                             |
| ---------------------- | ----------------------------------------------- |
| `Main`                 | Application startup                             |
| `Complaint`            | Common complaint data/behavior                  |
| `RoadComplaint`        | Road-specific complaint type when needed        |
| `WaterComplaint`       | Water-specific complaint type when needed       |
| `WasteComplaint`       | Waste-specific complaint type when needed       |
| `ElectricityComplaint` | Electricity-specific complaint type when needed |
| `AIAnalysisResult`     | Store structured AI analysis                    |
| `PriorityResult`       | Store calculated priority                       |
| `ComplaintStatus`      | Represent complaint processing state            |
| `AIProvider`           | AI service abstraction                          |
| `OnlineAIProvider`     | Communicate with external AI                    |
| `AIAnalyzer`           | Coordinate AI analysis                          |
| `AIResponseParser`     | Convert AI JSON to Java objects                 |
| `PriorityStrategy`     | Priority calculation abstraction                |
| `RuleBasedPriority`    | Calculate defined priority score                |
| `ComplaintManager`     | Coordinate application operations               |
| `ComplaintValidator`   | Validate user/complaint data                    |
| `DepartmentAssigner`   | Normalize/validate department                   |
| `SimilarityDetector`   | Find potentially related complaints             |
| `FileManager`          | Local JSON persistence                          |
| `MainFrame`            | Main Swing window                               |
| `ComplaintPanel`       | Complaint entry                                 |
| `AnalysisPanel`        | Display analysis                                |
| `HistoryPanel`         | Display/search/filter history                   |
| `DashboardPanel`       | Display statistics                              |

---

# 39. What Should NOT Be Done

The coding AI must NOT:

* Create unnecessary design patterns.
* Create dozens of interfaces.
* Create a separate class for every field.
* Create unnecessary inheritance hierarchies.
* Add Spring Boot.
* Add React.
* Add Python.
* Add MySQL/PostgreSQL unless explicitly required later.
* Add microservices.
* Add Docker.
* Add a custom machine-learning model.
* Add a local large language model.
* Create a complex dependency-injection framework.
* Create an unnecessary repository/service/controller explosion.
* Put business logic inside Swing event handlers.
* Put API communication directly inside GUI classes.
* Hard-code API keys.
* Pretend rule-based logic is AI.
* Pretend the priority score is an official public-sector standard.

---

# 40. OOP Viva Explanation

The project should be explainable in simple terms.

### Question: Where is encapsulation used?

Answer:

> Complaint data is stored in private fields and accessed through methods. This prevents other classes from directly modifying the object's internal state and allows validation.

### Question: Where is inheritance used?

Answer:

> Complaint is the general abstraction, and meaningful complaint-specific classes can extend it. Inheritance is used only where the subclass represents a genuine specialized complaint.

### Question: Where is abstraction used?

Answer:

> The project uses an abstract Complaint class and interfaces such as AIProvider and PriorityStrategy to hide implementation details.

### Question: Where is polymorphism used?

Answer:

> AIProvider is an interface. The application can work with an OnlineAIProvider or another implementation without changing the AIAnalyzer.

### Question: Why use an interface for AI?

Answer:

> It prevents the rest of the application from depending directly on one AI provider and makes testing and future provider replacement easier.

### Question: Why use multithreading?

Answer:

> AI communication is a network operation that can take time. It runs in the background so the Swing interface remains responsive.

### Question: Where is file handling used?

Answer:

> Complaint records are stored locally in a JSON file, allowing the application to preserve data between executions.

### Question: Where are collections used?

Answer:

> Complaints are stored in a List, while collections are also used for searching, filtering, and dashboard calculations.

### Question: Where is Stream API used?

Answer:

> Streams are used for operations such as filtering complaints by category or priority and counting matching complaints.

### Question: Where are lambda expressions used?

Answer:

> Lambdas are used for concise Swing event listeners and suitable collection operations.

### Question: Where is an inner class used?

Answer:

> An anonymous inner class can be used with SwingWorker to perform the AI request in the background while keeping the UI responsive.

---

# 41. OOP Design Quality Requirements

Before considering the OOP design complete, verify:

* [ ] Important entities are represented as classes.
* [ ] Fields are appropriately encapsulated.
* [ ] Constructors initialize objects correctly.
* [ ] Inheritance is meaningful.
* [ ] Abstraction is used where appropriate.
* [ ] Interfaces have genuine responsibilities.
* [ ] Polymorphism is actually demonstrated.
* [ ] Exceptions are handled properly.
* [ ] GUI does not contain core business logic.
* [ ] AI communication is separated from GUI.
* [ ] AI requests run without freezing the GUI.
* [ ] File I/O is isolated.
* [ ] Collections are used appropriately.
* [ ] Lambda expressions have meaningful use.
* [ ] Stream API has meaningful use.
* [ ] No artificial classes were added only for marks.
* [ ] No unnecessary framework was introduced.
* [ ] Code remains understandable to a student.

---

# 42. Implementation Priority

Implement OOP structure in this order:

```text
1. Model classes
       ↓
2. AIProvider abstraction
       ↓
3. OnlineAIProvider
       ↓
4. AIResponseParser
       ↓
5. AIAnalyzer
       ↓
6. PriorityStrategy
       ↓
7. RuleBasedPriority
       ↓
8. ComplaintValidator
       ↓
9. SimilarityDetector
       ↓
10. FileManager
       ↓
11. ComplaintManager
       ↓
12. Swing GUI
       ↓
13. Multithreading
       ↓
14. Lambda + Stream usage
       ↓
15. Testing and cleanup
```

---

# 43. Final OOP Design Principle

The project must demonstrate that Java OOP is being used to solve a real software problem.

The intended architecture is:

```text
REAL-WORLD PROBLEM
        ↓
JAVA OBJECTS
        ↓
ENCAPSULATION
        ↓
ABSTRACTION + INTERFACES
        ↓
POLYMORPHIC SERVICES
        ↓
AI INTEGRATION
        ↓
BUSINESS LOGIC
        ↓
FILE STORAGE
        ↓
SWING GUI
```

The goal is not to maximize the number of OOP concepts.

The goal is to use the required OOP concepts **naturally, correctly, and explainably**.

If a proposed implementation makes the project substantially larger without providing a clear functional or academic benefit, do not implement it.

**Priority order:**

```text
Correctness
>
Understandability
>
Meaningful OOP
>
Reliable AI integration
>
Maintainability
>
Additional features
```

End of `04_OOP_DESIGN.md`
