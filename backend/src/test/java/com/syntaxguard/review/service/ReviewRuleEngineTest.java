package com.syntaxguard.review.service;

import com.syntaxguard.review.domain.FindingSeverity;
import com.syntaxguard.review.domain.ReviewFinding;
import com.syntaxguard.review.service.ReviewRuleEngine.Analysis;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ReviewRuleEngineTest {

    private final ReviewRuleEngine engine = new ReviewRuleEngine();

    @Test
    void flagsHardcodedAwsKeyButMasksItInSnippet() {
        String diff = """
                diff --git a/src/main/resources/application.properties b/src/main/resources/application.properties
                --- a/src/main/resources/application.properties
                +++ b/src/main/resources/application.properties
                @@ -1,2 +1,3 @@
                 server.port=8080
                +aws.access.key=AKIAIOSFODNN7EXAMPLE
                """;

        Analysis analysis = engine.analyze(diff);

        List<ReviewFinding> secrets = analysis.findings().stream()
                .filter(f -> f.getRuleId().equals("SECRET_HARDCODED"))
                .toList();
        assertThat(secrets).isNotEmpty();
        assertThat(secrets).allMatch(f -> f.getSeverity() == FindingSeverity.CRITICAL);
        assertThat(secrets).noneMatch(f -> f.getDescription().contains("AKIAIOSFODNN7EXAMPLE"));
        assertThat(secrets.get(0).getLineNumber()).isEqualTo(2);
        assertThat(analysis.filesChanged()).isEqualTo(1);
        assertThat(analysis.addedLines()).isEqualTo(1);
    }

    @Test
    void ignoresPlaceholderSecretsAndEnvironmentLookups() {
        String diff = """
                diff --git a/src/main/java/App.java b/src/main/java/App.java
                --- a/src/main/java/App.java
                +++ b/src/main/java/App.java
                @@ -1,1 +1,3 @@
                +String apiKey = System.getenv("API_KEY");
                +String password = "${DB_PASSWORD}";
                """;

        Analysis analysis = engine.analyze(diff);

        assertThat(analysis.findings()).noneMatch(f -> f.getRuleId().equals("SECRET_HARDCODED"));
    }

    @Test
    void detectsSqlConcatenationAndDynamicExec() {
        String diff = """
                diff --git a/src/main/java/UserDao.java b/src/main/java/UserDao.java
                --- a/src/main/java/UserDao.java
                +++ b/src/main/java/UserDao.java
                @@ -10,1 +10,3 @@
                +String q = "SELECT * FROM users WHERE id = " + userId;
                +result = stmt.executeQuery(q);
                +Runtime.getRuntime().exec("rm -rf " + path);
                """;

        Analysis analysis = engine.analyze(diff);

        assertThat(analysis.findings()).extracting(ReviewFinding::getRuleId)
                .contains("SQL_INJECTION_RISK", "DANGEROUS_EXEC");
        assertThat(analysis.findings())
                .filteredOn(f -> f.getRuleId().equals("SQL_INJECTION_RISK"))
                .allMatch(f -> f.getSeverity() == FindingSeverity.HIGH);
    }

    @Test
    void flagsWeakCryptoSwallowedExceptionsDebugAndTodo() {
        String diff = """
                diff --git a/src/main/java/Crypto.java b/src/main/java/Crypto.java
                --- a/src/main/java/Crypto.java
                +++ b/src/main/java/Crypto.java
                @@ -1,1 +1,6 @@
                +MessageDigest md = MessageDigest.getInstance("MD5");
                +try { risky(); } catch (Exception e) {}
                +System.out.println("debug token=" + token);
                +// TODO remove before merge
                """;

        Analysis analysis = engine.analyze(diff);

        assertThat(analysis.findings()).extracting(ReviewFinding::getRuleId)
                .contains("WEAK_CRYPTO", "SWALLOWED_EXCEPTION", "DEBUG_STATEMENT", "TODO_FIXME");
    }

    @Test
    void skipsCommentedOutCodeForExecutableRules() {
        String diff = """
                diff --git a/src/main/java/App.java b/src/main/java/App.java
                --- a/src/main/java/App.java
                +++ b/src/main/java/App.java
                @@ -1,1 +1,2 @@
                +// console.log("leftover comment mentioning eval( and md5")
                """;

        Analysis analysis = engine.analyze(diff);

        assertThat(analysis.findings()).noneMatch(f ->
                f.getRuleId().equals("DEBUG_STATEMENT") || f.getRuleId().equals("WEAK_CRYPTO")
                        || f.getRuleId().equals("DANGEROUS_EXEC"));
    }

    @Test
    void flagsSourceChangesWithoutTests() {
        String diff = """
                diff --git a/src/main/java/OrderService.java b/src/main/java/OrderService.java
                --- a/src/main/java/OrderService.java
                +++ b/src/main/java/OrderService.java
                @@ -1,1 +1,2 @@
                +int total = price * quantity;
                """;

        Analysis analysis = engine.analyze(diff);

        assertThat(analysis.findings()).extracting(ReviewFinding::getRuleId).contains("TESTS_MISSING");
    }

    @Test
    void doesNotFlagTestsMissingWhenTestsAreTouched() {
        String diff = """
                diff --git a/src/main/java/OrderService.java b/src/main/java/OrderService.java
                --- a/src/main/java/OrderService.java
                +++ b/src/main/java/OrderService.java
                @@ -1,1 +1,2 @@
                +int total = price * quantity;
                diff --git a/src/test/java/OrderServiceTest.java b/src/test/java/OrderServiceTest.java
                --- a/src/test/java/OrderServiceTest.java
                +++ b/src/test/java/OrderServiceTest.java
                @@ -1,1 +1,2 @@
                +assertThat(service.total(2, 3)).isEqualTo(6);
                """;

        Analysis analysis = engine.analyze(diff);

        assertThat(analysis.findings()).noneMatch(f -> f.getRuleId().equals("TESTS_MISSING"));
        assertThat(analysis.filesChanged()).isEqualTo(2);
    }

    @Test
    void returnsEmptyDiffFindingForBlankDiff() {
        Analysis analysis = engine.analyze("   ");

        assertThat(analysis.findings()).hasSize(1);
        assertThat(analysis.findings().get(0).getRuleId()).isEqualTo("EMPTY_DIFF");
        assertThat(analysis.filesChanged()).isZero();
    }

    @Test
    void scoringSubtractsPenaltiesAndClampsAtZero() {
        List<ReviewFinding> findings = List.of(
                finding(FindingSeverity.CRITICAL),
                finding(FindingSeverity.HIGH),
                finding(FindingSeverity.MEDIUM),
                finding(FindingSeverity.LOW),
                finding(FindingSeverity.INFO));

        assertThat(ReviewScoring.score(findings)).isEqualTo(100 - 25 - 15 - 8 - 3);
        assertThat(ReviewScoring.score(List.of(
                finding(FindingSeverity.CRITICAL),
                finding(FindingSeverity.CRITICAL),
                finding(FindingSeverity.CRITICAL),
                finding(FindingSeverity.CRITICAL),
                finding(FindingSeverity.CRITICAL)))).isZero();
        assertThat(ReviewScoring.score(List.of())).isEqualTo(100);
    }

    private static ReviewFinding finding(FindingSeverity severity) {
        return new ReviewFinding("TEST", "CATEGORY", severity, com.syntaxguard.review.domain.FindingSource.RULE,
                "src/Main.java", 1, "title", "description", "suggestion");
    }
}
