package com.publiccomplaint.service;

/**
 * Verification harness for Module 3 (complaint input validation), mirroring the
 * Module 2 smoke-test approach: a plain-Java main class, no external test
 * framework (docs/07_PROJECT_RULES.md rule 40).
 *
 * <p>Covers the required cases: null, empty, whitespace-only, too short, valid,
 * maximum valid length, excessive length — plus boundary checks and the
 * "valid input meaning is preserved" rule.</p>
 *
 * <p>Run: java -cp "bin;bin-test" com.publiccomplaint.service.ValidatorSmokeTest</p>
 */
public final class ValidatorSmokeTest {

    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) throws Exception {
        ComplaintValidator validator = new ComplaintValidator();

        // Required case 1: null
        checkRejects(validator, null, "null input is rejected");

        // Required case 2: empty string
        checkRejects(validator, "", "empty string is rejected");

        // Required case 3: whitespace-only
        checkRejects(validator, "   ", "whitespace-only input is rejected");
        checkRejects(validator, "\t\n  ", "tab/newline-only input is rejected");

        // Required case 4: too short
        checkRejects(validator, "Problem", "9-char complaint is rejected (too short)");

        // Boundary: exactly minimum length
        checkAccepts(validator, "1234567890", "exactly 10 characters is accepted (minimum boundary)");

        // Required case 5: valid complaint
        checkAccepts(validator, "There is a large pothole near the college gate.",
                "normal valid complaint is accepted");

        // Required case 6: maximum valid length
        checkAccepts(validator, repeat('a', 2000), "exactly 2000 characters is accepted (maximum boundary)");

        // Required case 7: excessive length
        checkRejects(validator, repeat('a', 2001), "2001 characters is rejected (excessive)");

        // Meaning preservation: valid input is not altered beyond trimming
        String withPadding = "   Large pothole near the college gate.   ";
        check("validateAndNormalize only trims outer whitespace",
                "Large pothole near the college gate."
                        .equals(validator.validateAndNormalize(withPadding)));
        check("internal spacing is preserved",
                "two  spaces".equals(validator.validateAndNormalize("two  spaces")));

        // Clear, user-facing error messages (docs/07_PROJECT_RULES.md rule 38)
        try {
            validator.validate("");
            check("empty input produces a message", false);
        } catch (ValidationException e) {
            check("empty input message is user-friendly",
                    e.getMessage().contains("Please enter a complaint"));
        }
        try {
            validator.validate("short");
            check("short input produces a message", false);
        } catch (ValidationException e) {
            check("short input message states the minimum", e.getMessage().contains("10"));
        }
        try {
            validator.validate(repeat('a', 2500));
            check("long input produces a message", false);
        } catch (ValidationException e) {
            check("long input message states the limit", e.getMessage().contains("2000"));
        }

        // Independence: the validator must be stateless and reusable
        checkAccepts(validator, "Streetlight near the library is not working.",
                "validator remains usable after rejections (stateless)");

        System.out.println();
        System.out.println("Validator smoke test: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static void checkAccepts(ComplaintValidator validator, String input, String name) {
        try {
            validator.validate(input);
            check(name, true);
        } catch (ValidationException e) {
            System.out.println("FAIL  " + name + " (unexpected: " + e.getMessage() + ")");
            failed++;
        }
    }

    private static void checkRejects(ComplaintValidator validator, String input, String name) {
        try {
            validator.validate(input);
            check(name, false);
        } catch (ValidationException expected) {
            check(name, true);
        }
    }

    private static void check(String name, boolean condition) {
        if (condition) {
            passed++;
            System.out.println("PASS  " + name);
        } else {
            failed++;
            System.out.println("FAIL  " + name);
        }
    }

    private static String repeat(char c, int count) {
        StringBuilder sb = new StringBuilder(count);
        for (int i = 0; i < count; i++) {
            sb.append(c);
        }
        return sb.toString();
    }

    private ValidatorSmokeTest() {
    }
}
