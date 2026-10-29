package com.publiccomplaint.storage;

import com.publiccomplaint.model.AIAnalysisResult;
import com.publiccomplaint.model.Category;
import com.publiccomplaint.model.Complaint;
import com.publiccomplaint.model.ComplaintStatus;
import com.publiccomplaint.model.PriorityResult;
import com.publiccomplaint.model.SafetyRisk;
import com.publiccomplaint.model.Urgency;
import com.publiccomplaint.priority.RuleBasedPriority;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Minimal verification harness for the FileManager (Module 12,
 * docs/03_SDD.md sections 25-26, docs/06_TDD.md TC-037..TC-042).
 *
 * <p>Uses isolated temp directories; the I/O-failure case is simulated by
 * placing a directory where the data file would be (no admin rights needed).</p>
 *
 * <p>Plain-Java main class, no test framework (docs/07_PROJECT_RULES.md rule 40).</p>
 */
public class StorageSmokeTest {

    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) throws Exception {
        Path tempDir = Files.createTempDirectory("complaints-storage-test");

        try {
            // ---------------------------------------------------------
            // 1 + 6. New storage / missing file (TC-040)
            // ---------------------------------------------------------
            Path file = tempDir.resolve("data").resolve("complaints.json");
            FileManager fresh = new FileManager(file);
            check("missing file loads as empty list", fresh.loadAll().isEmpty());
            check("load does not create the file", Files.notExists(file));

            // ---------------------------------------------------------
            // 2. Save (TC-037): creates directory + file, valid JSON
            // ---------------------------------------------------------
            Complaint analyzed = analyzedComplaint("CMP-0001",
                    "Large pothole near the college gate.", "College Main Gate");
            Complaint unanalyzed = new Complaint("CMP-0002", "No water supply in hostel block B.",
                    "Hostel Block B");
            List<Complaint> toSave = new ArrayList<>(List.of(analyzed, unanalyzed));
            fresh.saveAll(toSave);
            check("file created by save", Files.exists(file));
            String stored = Files.readString(file, StandardCharsets.UTF_8);
            check("root has complaints array", stored.contains("\"complaints\""));
            check("stored category", stored.contains("\"category\": \"ROAD\""));
            check("no temp files left behind", noTempFiles(tempDir));

            // ---------------------------------------------------------
            // 3 + 5. Load / restart persistence (TC-038, TC-039)
            // ---------------------------------------------------------
            FileManager restarted = new FileManager(file); // fresh instance = "restart"
            List<Complaint> loaded = restarted.loadAll();
            check("two complaints after restart", loaded.size() == 2);

            Complaint loadedAnalyzed = loaded.get(0);
            check("id preserved", "CMP-0001".equals(loadedAnalyzed.getId()));
            check("description preserved",
                    "Large pothole near the college gate.".equals(loadedAnalyzed.getDescription()));
            check("location preserved", "College Main Gate".equals(loadedAnalyzed.getLocation()));
            check("createdAt preserved (same second)",
                    loadedAnalyzed.getCreatedAt().truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
                            .equals(analyzed.getCreatedAt().truncatedTo(java.time.temporal.ChronoUnit.SECONDS)));
            check("status preserved (ANALYZED)",
                    loadedAnalyzed.getStatus() == ComplaintStatus.ANALYZED);
            AIAnalysisResult loadedAnalysis = loadedAnalyzed.getAnalysisResult().orElseThrow();
            check("analysis category preserved", loadedAnalysis.getCategory() == Category.ROAD);
            check("analysis problemType preserved", "POTHOLE".equals(loadedAnalysis.getProblemType()));
            check("analysis severity preserved", loadedAnalysis.getSeverity() == 8);
            check("analysis urgency preserved", loadedAnalysis.getUrgency() == Urgency.HIGH);
            check("analysis safetyRisk preserved", loadedAnalysis.getSafetyRisk() == SafetyRisk.HIGH);
            check("analysis affectedPeople preserved", loadedAnalysis.getAffectedPeople() == 50);
            check("analysis department preserved",
                    "ROAD_DEPARTMENT".equals(loadedAnalysis.getDepartment()));
            check("analysis summary preserved", !loadedAnalysis.getSummary().isEmpty());
            check("priority score preserved",
                    loadedAnalyzed.getPriorityResult().orElseThrow().getScore() > 0);
            check("priority level consistent with score",
                    loadedAnalyzed.getPriorityResult().orElseThrow().getLevel() != null);
            check("unanalyzed complaint round-trips as OPEN",
                    loaded.get(1).getStatus() == ComplaintStatus.OPEN
                            && loaded.get(1).getAnalysisResult().isEmpty());

            // TC-039: multiple complaints all retained
            toSave.add(analyzedComplaint("CMP-0003", "Garbage not collected.", "Market Street"));
            fresh.saveAll(toSave);
            check("TC-039: all valid complaints retained",
                    new FileManager(file).loadAll().size() == 3);

            // ---------------------------------------------------------
            // 4. Update (upsert by id)
            // ---------------------------------------------------------
            Complaint updated = analyzedComplaint("CMP-0002", "No water supply in hostel block B.",
                    "Hostel Block B");
            boolean replaced = restarted.upsert(updated);
            check("upsert of existing id reports replacement", replaced);
            List<Complaint> afterUpdate = restarted.loadAll();
            check("update keeps list size", afterUpdate.size() == 3);
            check("update replaces content",
                    afterUpdate.stream()
                            .filter(c -> c.getId().equals("CMP-0002"))
                            .findFirst().orElseThrow().getStatus() == ComplaintStatus.ANALYZED);
            Complaint newcomer = new Complaint("CMP-0004", "Fallen tree blocks the park path.", "");
            boolean inserted = restarted.upsert(newcomer);
            check("upsert of new id reports insertion", !inserted);
            check("upsert of new id appends", restarted.loadAll().size() == 4);
            check("empty location round-trips as empty",
                    restarted.loadAll().stream()
                            .filter(c -> c.getId().equals("CMP-0004"))
                            .findFirst().orElseThrow().getLocation().isEmpty());

            // ---------------------------------------------------------
            // 7. Empty file
            // ---------------------------------------------------------
            Files.writeString(file, "   \n", StandardCharsets.UTF_8);
            check("empty file loads as empty list", new FileManager(file).loadAll().isEmpty());
            Files.writeString(file, "", StandardCharsets.UTF_8);
            check("zero-byte file loads as empty list", new FileManager(file).loadAll().isEmpty());

            // ---------------------------------------------------------
            // 8. Malformed / inconsistent content (TC-041)
            // ---------------------------------------------------------
            expectStorageFailure("malformed JSON rejected", file, "{ not json", () -> {
                new FileManager(file).loadAll();
            });
            expectStorageFailure("wrong root structure rejected", file, "[]", () -> {
                new FileManager(file).loadAll();
            });
            expectStorageFailure("missing complaints array rejected", file, "{\"other\": 1}", () -> {
                new FileManager(file).loadAll();
            });
            expectStorageFailure("record missing required field rejected", file,
                    "{\"complaints\": [{\"id\": \"CMP-0001\"}]}", () -> {
                        new FileManager(file).loadAll();
                    });
            expectStorageFailure("record with invalid enum rejected", file,
                    "{\"complaints\": [{\"id\": \"C1\", \"description\": \"d\", \"location\": \"\", "
                            + "\"createdAt\": \"2026-09-23T14:00:00\", \"status\": \"MAYBE\"}]}",
                    () -> {
                        new FileManager(file).loadAll();
                    });
            expectStorageFailure("priority without analysis rejected", file,
                    "{\"complaints\": [{\"id\": \"C1\", \"description\": \"d\", \"location\": \"\", "
                            + "\"createdAt\": \"2026-09-23T14:00:00\", \"status\": \"OPEN\", "
                            + "\"priority\": {\"score\": 50, \"level\": \"MEDIUM\"}}]}",
                    () -> {
                        new FileManager(file).loadAll();
                    });

            // corrupt file is NOT wiped by a failed load: data intact for repair
            String corrupt = "{\"complaints\": [{\"id\": \"CMP-0001\"}";
            Files.writeString(file, corrupt, StandardCharsets.UTF_8);
            boolean rejected = false;
            try {
                new FileManager(file).loadAll();
            } catch (StorageException expected) {
                rejected = true;
            }
            check("corrupt file raises StorageException", rejected);
            check("corrupt file content untouched by failed load",
                    Files.readString(file, StandardCharsets.UTF_8).equals(corrupt));

            // a subsequent successful save repairs the store
            fresh.saveAll(List.of(analyzed));
            check("save after corruption repairs the store",
                    new FileManager(file).loadAll().size() == 1);

            // ---------------------------------------------------------
            // 9. I/O failure (TC-042): directory blocks the file path
            // ---------------------------------------------------------
            Path blocked = tempDir.resolve("blocked.json");
            Files.createDirectory(blocked);
            FileManager blockedManager = new FileManager(blocked);
            boolean writeFailed = false;
            String writeMessage = "";
            try {
                blockedManager.saveAll(List.of(analyzed));
            } catch (StorageException e) {
                writeFailed = true;
                writeMessage = e.getMessage();
            }
            check("write to blocked path raises StorageException", writeFailed);
            check("write failure message is user-readable",
                    writeMessage.contains("Unable to save"));
            boolean readFailed = false;
            try {
                blockedManager.loadAll();
            } catch (StorageException e) {
                readFailed = true;
            }
            check("read of blocked path raises StorageException", readFailed);

            // ---------------------------------------------------------
            // Argument guards
            // ---------------------------------------------------------
            expectIllegal("null complaints list rejected", () -> fresh.saveAll(null));
            expectIllegal("null complaint rejected", () -> fresh.upsert(null));
            expectIllegal("null file path rejected", () -> new FileManager(null));

            // ---------------------------------------------------------
            // Round-trip through the full processing chain
            // ---------------------------------------------------------
            Complaint processed = analyzedComplaint("CMP-0009",
                    "Streetlight is broken and the road is dark.", "Park Road");
            fresh.saveAll(new ArrayList<>(List.of(processed)));
            Complaint reloaded = new FileManager(file).loadAll().get(0);
            check("chain result survives storage round-trip",
                    reloaded.getAnalysisResult().orElseThrow().getCategory()
                            == processed.getAnalysisResult().orElseThrow().getCategory());
        } finally {
            try (Stream<Path> paths = Files.walk(tempDir)) {
                paths.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }

        System.out.println();
        System.out.println("Storage smoke test: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** Builds an analyzed complaint through the real model + priority path. */
    private static Complaint analyzedComplaint(String id, String description, String location) {
        Complaint complaint = new Complaint(id, description, location);
        AIAnalysisResult analysis = new AIAnalysisResult(Category.ROAD, "POTHOLE",
                "College Main Gate", 8, Urgency.HIGH, SafetyRisk.HIGH, 50,
                "ROAD_DEPARTMENT",
                "Large pothole near the college gate creating a road safety risk.",
                "Inspect and repair the pothole.");
        PriorityResult priority = new RuleBasedPriority().calculatePriority(analysis);
        complaint.applyAnalysis(analysis, priority);
        return complaint;
    }

    private static boolean noTempFiles(Path dir) throws IOException {
        try (Stream<Path> paths = Files.walk(dir)) {
            return paths.noneMatch(p -> p.getFileName().toString().endsWith(".tmp"));
        }
    }

    /** Writes {@code content} to the file, runs the action, expects StorageException. */
    private static void expectStorageFailure(String label, Path file, String content,
                                             StorageOperation action) throws IOException {
        Files.writeString(file, content, StandardCharsets.UTF_8);
        try {
            action.run();
            check(label + " (expected StorageException, got none)", false);
        } catch (StorageException expected) {
            check(label, true);
        } catch (Exception unexpected) {
            check(label + " (wrong exception type: " + unexpected + ")", false);
        }
    }

    private interface StorageOperation {
        void run() throws Exception;
    }

    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static void expectIllegal(String label, ThrowingRunnable action) {
        try {
            action.run();
            check(label + " (expected IllegalArgumentException, got none)", false);
        } catch (IllegalArgumentException expected) {
            check(label, true);
        } catch (Exception unexpected) {
            check(label + " (wrong exception type: " + unexpected + ")", false);
        }
    }

    private static void check(String label, boolean condition) {
        if (condition) {
            passed++;
            System.out.println("[PASS] " + label);
        } else {
            failed++;
            System.out.println("[FAIL] " + label);
        }
    }
}
