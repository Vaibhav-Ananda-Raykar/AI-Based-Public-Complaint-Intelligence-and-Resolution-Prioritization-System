package com.publiccomplaint.service;

import com.publiccomplaint.model.Category;
import com.publiccomplaint.model.Complaint;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Lightweight, deterministic similarity detection between complaints
 * (docs/03_SDD.md sections 23-24, docs/07_PROJECT_RULES.md rule 32).
 *
 * <p>Pure Java text comparison - no ML, no embeddings, no vector database,
 * no external AI similarity API (docs/03_SDD.md section 23: "must not require
 * a complex machine-learning infrastructure").</p>
 *
 * <p><b>Exact scoring rule (documented as required by the module spec):</b></p>
 *
 * <pre>
 * 1. Normalize text: lowercase, strip punctuation, split on whitespace.
 * 2. Tokenize; remove common English stop words (the, is, near, ...) so only
 *    meaningful words remain.
 * 3. textScore     = round(100 * |tokens(A) inter tokens(B)| / min(|A|, |B|))
 *                    (overlap coefficient: the share of the smaller text's
 *                    meaningful words found in the other, 0-100; tolerant of
 *                    paraphrase, unlike strict Jaccard - required for
 *                    docs/06_TDD.md TC-046/TC-048 wording variations)
 * 4. categoryScore = 100 if both complaints carry the same analysis category,
 *                    otherwise 0 (unanalyzed complaints contribute 0).
 * 5. locationScore = 100 if both locations are non-empty and share at least
 *                    one meaningful token, otherwise 0.
 * 6. similarity    = round(0.60 * textScore + 0.25 * categoryScore
 *                          + 0.15 * locationScore)
 * </pre>
 *
 * <p><b>Decision rule:</b> a pair is reported as "potentially related" when
 * {@code similarity >= RELATED_THRESHOLD (25)} AND {@code textScore >=
 * MIN_TEXT_SIMILARITY (30)}. The text condition is the primary guard: two
 * different problems that merely share a category and area (text overlap 0)
 * are never flagged, however strong the category/location boost is.</p>
 *
 * <p><b>Recurrence rule for the priority engine (Java-derived, documented):</b>
 * recurrence = the number of POTENTIALLY RELATED existing complaints for the
 * target, as returned by {@link #countRelatedComplaints}. The caller passes
 * this count to {@code PriorityStrategy.calculatePriority(analysis, count)},
 * where it saturates at the engine's REPORTS_FULL_CAP (25). Nothing here invents
 * recurrence data, and matches are always labeled "potentially related" -
 * never "confirmed duplicate" (rule 32).</p>
 *
 * <p>Stateless, deterministic, side-effect free: no AI calls, no I/O, no GUI.</p>
 */
public class SimilarityDetector {

    /** Minimum combined similarity for "potentially related". */
    public static final int RELATED_THRESHOLD = 25;

    /** Minimum text overlap so shared category/location alone never triggers. */
    public static final int MIN_TEXT_SIMILARITY = 30;

    /** Combined-similarity weights in percent (sum = 100). */
    public static final int WEIGHT_TEXT = 60;
    public static final int WEIGHT_CATEGORY = 25;
    public static final int WEIGHT_LOCATION = 15;

    private static final Set<String> STOP_WORDS = Set.of(
            "a", "an", "and", "are", "as", "at", "be", "been", "being", "but", "by",
            "can", "could", "do", "does", "for", "from", "had", "has", "have",
            "how", "in", "is", "it", "its", "may", "me", "might", "near", "no",
            "not", "of", "on", "or", "our", "outside", "please", "should", "so",
            "some", "than", "that", "the", "their", "them", "then", "there",
            "these", "they", "this", "to", "up", "us", "was", "we", "were",
            "what", "when", "where", "which", "while", "who", "why", "will",
            "with", "would", "you", "your",
            // common prepositions/adverbs that carry no topic meaning
            "about", "above", "across", "after", "against", "along", "also",
            "among", "around", "before", "behind", "below", "beside", "besides",
            "between", "beyond", "during", "into", "just", "only", "onto",
            "over", "still", "through", "toward", "towards", "under", "until",
            "upon", "very", "within", "without");

    /**
     * One compared complaint with its similarity scores (rule 29-style
     * explainability: both the component and the combined score are kept).
     */
    public static final class SimilarMatch {
        private final Complaint complaint;
        private final int textScore;
        private final int combinedScore;

        SimilarMatch(Complaint complaint, int textScore, int combinedScore) {
            this.complaint = complaint;
            this.textScore = textScore;
            this.combinedScore = combinedScore;
        }

        public Complaint getComplaint() {
            return complaint;
        }

        /** Text similarity component, 0-100. */
        public int getTextScore() {
            return textScore;
        }

        /** Combined similarity, 0-100. */
        public int getCombinedScore() {
            return combinedScore;
        }

        public boolean isPotentiallyRelated() {
            return combinedScore >= RELATED_THRESHOLD && textScore >= MIN_TEXT_SIMILARITY;
        }

        @Override
        public String toString() {
            return "SimilarMatch{complaint=" + complaint.getId()
                    + ", text=" + textScore + ", combined=" + combinedScore + '}';
        }
    }

    /**
     * Compares two complaints. Returns empty when either argument is null.
     *
     * @return a match with the component scores; use
     *         {@link SimilarMatch#isPotentiallyRelated()} for the decision
     */
    public Optional<SimilarMatch> compare(Complaint a, Complaint b) {
        if (a == null || b == null) {
            return Optional.empty();
        }
        int textScore = textSimilarity(a.getDescription(), b.getDescription());
        int categoryScore = sameCategory(a, b) ? 100 : 0;
        int locationScore = locationsOverlap(a.getLocation(), b.getLocation()) ? 100 : 0;
        long weighted = (long) WEIGHT_TEXT * textScore
                + (long) WEIGHT_CATEGORY * categoryScore
                + (long) WEIGHT_LOCATION * locationScore;
        int combined = (int) Math.round(weighted / 100.0);
        return Optional.of(new SimilarMatch(b, textScore, combined));
    }

    /**
     * Component-based comparison used BEFORE a complaint object exists (the
     * {@code ComplaintManager} workflow computes recurrence from the analysis
     * and the new complaint's text/location, because a Complaint cannot carry
     * an analysis without a priority yet). Same scoring as {@link #compare}.
     *
     * @param targetText     new complaint's description
     * @param targetLocation new complaint's location (may be blank)
     * @param targetCategory analyzed category of the new complaint (may be null
     *                       when not yet analyzed)
     * @param candidate      an existing complaint
     */
    public Optional<SimilarMatch> compareComponents(String targetText, String targetLocation,
                                                    Category targetCategory, Complaint candidate) {
        if (candidate == null) {
            return Optional.empty();
        }
        int textScore = textSimilarity(targetText, candidate.getDescription());
        Category candidateCategory = candidate.getAnalysisResult()
                .map(com.publiccomplaint.model.AIAnalysisResult::getCategory).orElse(null);
        int categoryScore = targetCategory != null && targetCategory == candidateCategory ? 100 : 0;
        int locationScore = locationsOverlap(targetLocation, candidate.getLocation()) ? 100 : 0;
        long weighted = (long) WEIGHT_TEXT * textScore
                + (long) WEIGHT_CATEGORY * categoryScore
                + (long) WEIGHT_LOCATION * locationScore;
        int combined = (int) Math.round(weighted / 100.0);
        return Optional.of(new SimilarMatch(candidate, textScore, combined));
    }

    /**
     * Recurrence count for a not-yet-built complaint (component inputs), for
     * the priority engine. Same "potentially related" decision rule as
     * {@link #countRelatedComplaints}.
     */
    public int countRelatedComponents(String targetText, String targetLocation,
                                      Category targetCategory, List<Complaint> candidates) {
        if (targetText == null || targetText.isBlank()) {
            throw new IllegalArgumentException("targetText must not be null or blank");
        }
        if (candidates == null) {
            throw new IllegalArgumentException("candidates must not be null");
        }
        int count = 0;
        for (Complaint candidate : candidates) {
            if (candidate == null) {
                continue;
            }
            if (compareComponents(targetText, targetLocation, targetCategory, candidate)
                    .filter(SimilarMatch::isPotentiallyRelated)
                    .isPresent()) {
                count++;
            }
        }
        return count;
    }

    /**
     * Finds all potentially related complaints among the candidates.
     *
     * @param target     the complaint to compare against
     * @param candidates existing complaints; the target itself (same id or same
     *                   object) is always excluded
     * @return matches sorted by combined similarity (descending, then id ascending
     *         for determinism)
     */
    public List<SimilarMatch> findRelatedComplaints(Complaint target, List<Complaint> candidates) {
        if (target == null) {
            throw new IllegalArgumentException("target must not be null");
        }
        if (candidates == null) {
            throw new IllegalArgumentException("candidates must not be null");
        }
        List<SimilarMatch> matches = new ArrayList<>();
        for (Complaint candidate : candidates) {
            if (candidate == null || candidate.getId().equals(target.getId())) {
                continue;
            }
            compare(target, candidate)
                    .filter(SimilarMatch::isPotentiallyRelated)
                    .ifPresent(matches::add);
        }
        matches.sort(Comparator.comparingInt(SimilarityDetector.SimilarMatch::getCombinedScore)
                .reversed()
                .thenComparing(m -> m.getComplaint().getId()));
        return matches;
    }

    /**
     * Java-derived recurrence count for the priority engine (see class
     * documentation for the exact rule).
     *
     * @return the number of potentially related complaints
     */
    public int countRelatedComplaints(Complaint target, List<Complaint> candidates) {
        return findRelatedComplaints(target, candidates).size();
    }

    // ------------------------------------------------------------------
    // Text similarity
    // ------------------------------------------------------------------

    /**
     * Overlap coefficient of the meaningful tokens of two texts, 0-100:
     * {@code 100 * |A inter B| / min(|A|, |B|)}. Empty/blank texts have no
     * meaningful tokens and yield 0.
     */
    public int textSimilarity(String textA, String textB) {
        Set<String> tokensA = meaningfulTokens(textA);
        Set<String> tokensB = meaningfulTokens(textB);
        if (tokensA.isEmpty() || tokensB.isEmpty()) {
            return 0;
        }
        long common = tokensA.stream().filter(tokensB::contains).count();
        int smallerSet = Math.min(tokensA.size(), tokensB.size());
        return (int) Math.round(100.0 * common / smallerSet);
    }

    /** Lowercases, strips punctuation, tokenizes, and removes stop words. */
    private static Set<String> meaningfulTokens(String text) {
        if (text == null || text.isBlank()) {
            return Set.of();
        }
        String normalized = text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ");
        Set<String> tokens = new LinkedHashSet<>();
        for (String token : normalized.trim().split("\\s+")) {
            if (!token.isEmpty() && !STOP_WORDS.contains(token)) {
                tokens.add(token);
            }
        }
        return tokens;
    }

    private static boolean sameCategory(Complaint a, Complaint b) {
        Optional<Category> categoryA = a.getAnalysisResult().map(
                com.publiccomplaint.model.AIAnalysisResult::getCategory);
        Optional<Category> categoryB = b.getAnalysisResult().map(
                com.publiccomplaint.model.AIAnalysisResult::getCategory);
        return categoryA.isPresent() && categoryA.equals(categoryB);
    }

    private static boolean locationsOverlap(String locationA, String locationB) {
        Set<String> tokensA = meaningfulTokens(locationA);
        Set<String> tokensB = meaningfulTokens(locationB);
        if (tokensA.isEmpty() || tokensB.isEmpty()) {
            return false;
        }
        for (String token : tokensA) {
            if (tokensB.contains(token)) {
                return true;
            }
        }
        return false;
    }
}
