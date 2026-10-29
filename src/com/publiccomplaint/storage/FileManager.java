package com.publiccomplaint.storage;

import com.eclipsesource.json.Json;
import com.eclipsesource.json.JsonArray;
import com.eclipsesource.json.JsonObject;
import com.eclipsesource.json.JsonValue;
import com.eclipsesource.json.WriterConfig;
import com.publiccomplaint.model.AIAnalysisResult;
import com.publiccomplaint.model.Category;
import com.publiccomplaint.model.Complaint;
import com.publiccomplaint.model.ComplaintStatus;
import com.publiccomplaint.model.PriorityLevel;
import com.publiccomplaint.model.PriorityResult;
import com.publiccomplaint.model.SafetyRisk;
import com.publiccomplaint.model.Urgency;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Handles persistent local storage of complaints in
 * {@code data/complaints.json} (docs/03_SDD.md section 25.1, section 26).
 *
 * <p>Responsibilities (SDD section 25.1): save, load, create the data file if
 * necessary, handle file errors, serialize/deserialize complaint objects.
 * The GUI never touches the storage file directly.</p>
 *
 * <p>Error handling (module spec + docs/06_TDD.md TC-040..TC-042): a missing
 * file is NOT an error (first launch, SRS FR-024); an empty file is treated as
 * no complaints; malformed JSON or records with missing/invalid required fields
 * raise {@link StorageException} with a user-readable message - data is never
 * silently dropped or overwritten. Write failures are also
 * {@link StorageException}s.</p>
 *
 * <p>Write strategy: serialize fully in memory, write to a temp file in the
 * same directory, then atomically move onto the target file, so a crash can
 * never leave a half-written store. Security: only complaint fields are
 * serialized - no API keys, secrets, or extra personal data.</p>
 */
public class FileManager implements ComplaintStore {

    /** Default storage location relative to the working directory. */
    public static final Path DEFAULT_FILE = Path.of("data", "complaints.json");

    private final Path file;

    /** Creates a FileManager for the default {@code data/complaints.json}. */
    public FileManager() {
        this(DEFAULT_FILE);
    }

    /** Creates a FileManager for a specific storage file (used by tests). */
    public FileManager(Path file) {
        if (file == null) {
            throw new IllegalArgumentException("file must not be null");
        }
        this.file = file;
    }

    // ------------------------------------------------------------------
    // Required operations: save, load, update
    // ------------------------------------------------------------------

    /**
     * Replaces the stored collection with the given complaints
     * ("save complaints").
     *
     * @throws StorageException on any I/O failure
     */
    @Override
    public void saveAll(List<Complaint> complaints) throws StorageException {
        if (complaints == null) {
            throw new IllegalArgumentException("complaints must not be null");
        }
        JsonArray array = new JsonArray();
        for (Complaint complaint : complaints) {
            array.add(toJson(complaint));
        }
        JsonObject root = new JsonObject();
        root.add("complaints", array);
        writeAtomically(root);
    }

    /**
     * Loads all complaints. A missing or empty file yields an empty list
     * (TC-040, first launch); malformed content raises {@link StorageException}
     * (TC-041) instead of crashing or silently wiping data.
     */
    @Override
    public List<Complaint> loadAll() throws StorageException {
        if (Files.notExists(file)) {
            return new ArrayList<>();
        }
        String content;
        try {
            content = Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new StorageException("Unable to read the complaint data file: " + file, e);
        }
        if (content.isBlank()) {
            return new ArrayList<>();
        }

        JsonValue parsed;
        try {
            parsed = Json.parse(content);
        } catch (RuntimeException e) {
            throw new StorageException("The complaint data file is not valid JSON. "
                    + "Please restore or remove the file: " + file, e);
        }
        if (!parsed.isObject() || parsed.asObject().get("complaints") == null
                || !parsed.asObject().get("complaints").isArray()) {
            throw new StorageException("The complaint data file has an unexpected "
                    + "structure. Please restore or remove the file: " + file);
        }

        List<Complaint> complaints = new ArrayList<>();
        int index = 0;
        for (JsonValue entry : parsed.asObject().get("complaints").asArray()) {
            complaints.add(fromJson(entry, index++));
        }
        return complaints;
    }

    /**
     * Update operation: inserts a complaint or replaces the stored one with
     * the same id (used after analysis to persist the updated object).
     *
     * @return true if an existing complaint was replaced
     * @throws StorageException on any I/O failure
     */
    @Override
    public boolean upsert(Complaint complaint) throws StorageException {
        if (complaint == null) {
            throw new IllegalArgumentException("complaint must not be null");
        }
        Map<String, Complaint> byId = new LinkedHashMap<>();
        for (Complaint existing : loadAll()) {
            byId.put(existing.getId(), existing);
        }
        boolean replaced = byId.put(complaint.getId(), complaint) != null;
        saveAll(new ArrayList<>(byId.values()));
        return replaced;
    }

    // ------------------------------------------------------------------
    // Serialization (docs/03_SDD.md section 26)
    // ------------------------------------------------------------------

    private JsonObject toJson(Complaint complaint) {
        JsonObject object = new JsonObject();
        object.add("id", complaint.getId());
        object.add("description", complaint.getDescription());
        object.add("location", complaint.getLocation());
        object.add("createdAt", complaint.getCreatedAt().toString());
        object.add("status", complaint.getStatus().name());

        Optional<AIAnalysisResult> analysis = complaint.getAnalysisResult();
        if (analysis.isPresent()) {
            AIAnalysisResult a = analysis.get();
            JsonObject analysisObject = new JsonObject();
            analysisObject.add("category", a.getCategory().name());
            analysisObject.add("problemType", a.getProblemType());
            analysisObject.add("location", a.getLocation());
            analysisObject.add("severity", a.getSeverity());
            analysisObject.add("urgency", a.getUrgency().name());
            analysisObject.add("safetyRisk", a.getSafetyRisk().name());
            analysisObject.add("affectedPeople", a.getAffectedPeople());
            analysisObject.add("department", a.getDepartment());
            analysisObject.add("summary", a.getSummary());
            analysisObject.add("suggestedAction", a.getSuggestedAction());
            object.add("analysis", analysisObject);
        }

        Optional<PriorityResult> priority = complaint.getPriorityResult();
        if (priority.isPresent()) {
            PriorityResult p = priority.get();
            JsonObject priorityObject = new JsonObject();
            priorityObject.add("score", p.getScore());
            priorityObject.add("level", p.getLevel().name());
            object.add("priority", priorityObject);
        }
        return object;
    }

    /** Rebuilds a complaint from its stored form; any inconsistency is an error. */
    private Complaint fromJson(JsonValue entry, int index) throws StorageException {
        if (!entry.isObject()) {
            throw new StorageException("Complaint record #" + index + " is not a JSON object.");
        }
        JsonObject object = entry.asObject();
        String id = requireString(object, "id", index);
        String description = requireString(object, "description", index);
        // location is optional; a missing field is stored as empty (never invented)
        JsonValue locationValue = object.get("location");
        String location = locationValue != null && locationValue.isString()
                ? locationValue.asString() : "";
        String createdAtText = requireString(object, "createdAt", index);
        String statusText = requireString(object, "status", index);

        LocalDateTime createdAt;
        try {
            createdAt = LocalDateTime.parse(createdAtText);
        } catch (RuntimeException e) {
            throw new StorageException("Complaint record #" + index
                    + " has an invalid createdAt timestamp: " + createdAtText, e);
        }
        ComplaintStatus status;
        try {
            status = ComplaintStatus.valueOf(statusText);
        } catch (RuntimeException e) {
            throw new StorageException("Complaint record #" + index
                    + " has an invalid status: " + statusText, e);
        }

        Complaint complaint = new Complaint(id, description, location, createdAt, status);

        JsonValue analysis = object.get("analysis");
        if (analysis != null && !analysis.isNull()) {
            if (!analysis.isObject()) {
                throw new StorageException("Complaint record #" + index
                        + " has a malformed analysis.");
            }
            complaint.applyAnalysis(parseAnalysis(analysis.asObject(), index),
                    parsePriority(object.get("priority"), index));
        } else if (object.get("priority") != null && !object.get("priority").isNull()) {
            throw new StorageException("Complaint record #" + index
                    + " has a priority without analysis.");
        }
        return complaint;
    }

    private AIAnalysisResult parseAnalysis(JsonObject a, int index) throws StorageException {
        String categoryText = requireString(a, "category", index);
        Category category;
        try {
            category = Category.valueOf(categoryText);
        } catch (RuntimeException e) {
            throw new StorageException("Complaint record #" + index
                    + " has an invalid category: " + categoryText, e);
        }
        return new AIAnalysisResult(
                category,
                requireString(a, "problemType", index),
                requireString(a, "location", index),
                requireInt(a, "severity", index, AIAnalysisResult.MIN_SEVERITY, AIAnalysisResult.MAX_SEVERITY),
                requireEnum(a, "urgency", index, Urgency.class),
                requireEnum(a, "safetyRisk", index, SafetyRisk.class),
                requireInt(a, "affectedPeople", index, 0, Integer.MAX_VALUE),
                requireString(a, "department", index),
                requireString(a, "summary", index),
                requireString(a, "suggestedAction", index));
    }

    private PriorityResult parsePriority(JsonValue value, int index) throws StorageException {
        if (value == null || value.isNull() || !value.isObject()) {
            throw new StorageException("Complaint record #" + index + " has a malformed priority.");
        }
        JsonObject p = value.asObject();
        int score = requireInt(p, "score", index, 0, 100);
        String levelText = requireString(p, "level", index);
        try {
            PriorityLevel.valueOf(levelText);
        } catch (RuntimeException e) {
            throw new StorageException("Complaint record #" + index
                    + " has an invalid priority level: " + levelText, e);
        }
        // The level is re-derived from the score by PriorityResult, so a stored
        // score/level pair can never disagree after loading.
        return new PriorityResult(score);
    }

    // ------------------------------------------------------------------
    // Field helpers
    // ------------------------------------------------------------------

    private static String requireString(JsonObject object, String field, int index)
            throws StorageException {
        JsonValue value = object.get(field);
        if (value == null || !value.isString()) {
            throw new StorageException("Complaint record #" + index + " is missing field '"
                    + field + "'.");
        }
        return value.asString();
    }

    private static int requireInt(JsonObject object, String field, int index, int min, int max)
            throws StorageException {
        JsonValue value = object.get(field);
        if (value == null || !value.isNumber()) {
            throw new StorageException("Complaint record #" + index + " is missing numeric field '"
                    + field + "'.");
        }
        int number;
        try {
            number = Integer.parseInt(value.toString());
        } catch (NumberFormatException e) {
            throw new StorageException("Complaint record #" + index + " field '" + field
                    + "' must be a whole number.", e);
        }
        if (number < min || number > max) {
            throw new StorageException("Complaint record #" + index + " field '" + field
                    + "' must be between " + min + " and " + max + ", got: " + number);
        }
        return number;
    }

    private static <T extends Enum<T>> T requireEnum(JsonObject object, String field, int index,
                                                     Class<T> enumType) throws StorageException {
        JsonValue value = object.get(field);
        if (value == null || !value.isString()) {
            throw new StorageException("Complaint record #" + index + " is missing field '"
                    + field + "'.");
        }
        try {
            return Enum.valueOf(enumType, value.asString());
        } catch (IllegalArgumentException e) {
            throw new StorageException("Complaint record #" + index + " has an invalid " + field
                    + ": " + value.asString(), e);
        }
    }

    // ------------------------------------------------------------------
    // File helpers
    // ------------------------------------------------------------------

    private void writeAtomically(JsonObject root) throws StorageException {
        try {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path temp = Files.createTempFile(parent, "complaints", ".tmp");
            try {
                Files.writeString(temp, root.toString(WriterConfig.PRETTY_PRINT),
                        StandardCharsets.UTF_8);
                try {
                    Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING,
                            StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException e) {
            throw new StorageException("Unable to save complaints to " + file
                    + ". Please check file permissions and disk space.", e);
        }
    }
}
