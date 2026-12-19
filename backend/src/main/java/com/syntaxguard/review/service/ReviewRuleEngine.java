package com.syntaxguard.review.service;

import com.syntaxguard.review.domain.FindingSeverity;
import com.syntaxguard.review.domain.FindingSource;
import com.syntaxguard.review.domain.ReviewFinding;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic, dependency-free static analysis over the added lines of a
 * unified diff. Each rule carries a severity that feeds the review score.
 */
@Component
public class ReviewRuleEngine {

    private static final int LARGE_PR_FILE_THRESHOLD = 15;
    private static final int MAX_FINDINGS_PER_RULE_PER_PR = 10;

    private static final Pattern HUNK = Pattern.compile("@@ -\\d+(?:,\\d+)? \\+(\\d+)(?:,\\d+)? @@");
    private static final Pattern SECRET_ASSIGNMENT = Pattern.compile(
            "(?i)\\b(api[_-]?key|secret|password|passwd|access[_-]?token|auth[_-]?token|private[_-]?key)\\b\\s*[:=]\\s*[\"'][^\"']{8,}[\"']");
    private static final Pattern AWS_ACCESS_KEY = Pattern.compile("AKIA[0-9A-Z]{16}");
    private static final Pattern PLACEHOLDER = Pattern.compile(
            "(?i)(example|placeholder|changeme|change[_-]?me|your[_-]|xxx+|dummy|sample|\\$\\{|<[^>]+>|process\\.env|System\\.getenv)");
    private static final Pattern DANGEROUS_EXEC = Pattern.compile(
            "\\beval\\s*\\(|\\bexec\\s*\\(|new\\s+Function\\s*\\(|Runtime\\.getRuntime\\(\\)\\.exec\\s*\\(");
    private static final Pattern SQL_CONCAT_LITERAL = Pattern.compile("(?i)\"(select|insert|update|delete)\\b[^\"]*\"\\s*\\+");
    private static final Pattern SQL_EXECUTION_CONCAT = Pattern.compile(
            "(?i)(executeQuery|executeUpdate|createQuery|createNativeQuery|prepareStatement)\\s*\\(.*\\+");
    private static final Pattern WEAK_CRYPTO = Pattern.compile(
            "(?i)\\b(md5|sha1|sha-1|des|rc4)\\b|/ECB/|getInstance\\(\\s*\"(MD5|SHA-1|DES)");
    private static final Pattern TODO_MARKER = Pattern.compile("(?i)\\b(TODO|FIXME|HACK)\\b");
    private static final Pattern DEBUG_STATEMENT = Pattern.compile(
            "console\\.log\\s*\\(|System\\.out\\.println\\s*\\(|\\.printStackTrace\\s*\\(");
    private static final Pattern SWALLOWED_EXCEPTION = Pattern.compile("catch\\s*\\([^)]*\\)\\s*\\{\\s*}");
    private static final Pattern SOURCE_FILE = Pattern.compile("(?i).*\\.(java|kt|js|jsx|ts|tsx|py|go|rb|cs|php|c|cc|cpp|h)$");
    private static final Pattern TEST_PATH = Pattern.compile(
            "(?i)(^|/)(src/test|tests?|__tests__|spec)/|(\\.|_)(test|spec)\\.[a-z0-9]+$");

    public Analysis analyze(String diff) {
        List<ReviewFinding> findings = new ArrayList<>();
        if (diff == null || diff.isBlank()) {
            findings.add(rule("EMPTY_DIFF", "MAINTAINABILITY", FindingSeverity.INFO, null, null,
                    "No textual diff available",
                    "GitHub returned an empty diff (binary files only, an oversized diff, or no content changes).",
                    "Review the pull request manually."));
            return new Analysis(findings, 0, 0);
        }

        List<String> files = new ArrayList<>();
        String currentFile = null;
        int newLineNumber = 0;
        int addedLines = 0;
        int[] perRuleCounts = new int[Rule.values().length];

        for (String raw : diff.split("\n", -1)) {
            String line = raw.endsWith("\r") ? raw.substring(0, raw.length() - 1) : raw;

            if (line.startsWith("diff --git ")) {
                currentFile = null;
                continue;
            }
            if (line.startsWith("+++ ")) {
                String target = line.substring(4).trim();
                if (target.startsWith("b/")) {
                    target = target.substring(2);
                }
                currentFile = "/dev/null".equals(target) ? null : target;
                if (currentFile != null) {
                    files.add(currentFile);
                }
                continue;
            }
            if (line.startsWith("--- ")) {
                continue;
            }
            if (line.startsWith("@@")) {
                Matcher matcher = HUNK.matcher(line);
                if (matcher.find()) {
                    newLineNumber = Integer.parseInt(matcher.group(1));
                }
                continue;
            }
            if (currentFile == null) {
                continue;
            }
            if (line.startsWith("+")) {
                String content = line.substring(1);
                addedLines++;
                analyzeAddedLine(currentFile, newLineNumber, content, findings, perRuleCounts);
                newLineNumber++;
            } else if (line.startsWith(" ")) {
                newLineNumber++;
            }
        }

        int filesChanged = files.size();
        if (filesChanged > LARGE_PR_FILE_THRESHOLD) {
            findings.add(rule("PR_TOO_LARGE", "MAINTAINABILITY", FindingSeverity.LOW, null, null,
                    "Large pull request touches " + filesChanged + " files",
                    "Reviewing more than " + LARGE_PR_FILE_THRESHOLD + " changed files at once increases the risk of missed defects.",
                    "Split the change into smaller, focused pull requests where possible."));
        }

        boolean touchesTests = files.stream().anyMatch(path -> TEST_PATH.matcher(path).find());
        boolean touchesSource = files.stream().anyMatch(path ->
                SOURCE_FILE.matcher(path).find() && !TEST_PATH.matcher(path).find());
        if (touchesSource && !touchesTests) {
            findings.add(rule("TESTS_MISSING", "TESTING", FindingSeverity.LOW, null, null,
                    "Source changes without test changes",
                    "Application code was modified (" + filesChanged + " file(s) changed) but no test files were added or updated.",
                    "Add or update automated tests that cover the new behaviour and edge cases."));
        }

        return new Analysis(findings, filesChanged, addedLines);
    }

    private void analyzeAddedLine(String file, int lineNumber, String content,
                                  List<ReviewFinding> findings, int[] perRuleCounts) {
        String trimmed = content.trim();
        if (trimmed.isEmpty()) {
            return;
        }
        boolean commentLine = trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.startsWith("/*")
                || trimmed.startsWith("#") && !trimmed.startsWith("#include");
        String snippet = snippet(content);

        if (increment(perRuleCounts, Rule.SECRET_HARDCODED, AWS_ACCESS_KEY.matcher(content).find())) {
            findings.add(rule("SECRET_HARDCODED", "SECURITY", FindingSeverity.CRITICAL, file, lineNumber,
                    "Possible AWS access key committed",
                    "An added line matches the AWS access key format: `" + snippet + "`.",
                    "Remove the key, rotate it immediately and load credentials from a secrets manager or environment variable."));
        }
        if (increment(perRuleCounts, Rule.SECRET_HARDCODED, !commentLine
                && SECRET_ASSIGNMENT.matcher(content).find() && !PLACEHOLDER.matcher(content).find())) {
            findings.add(rule("SECRET_HARDCODED", "SECURITY", FindingSeverity.CRITICAL, file, lineNumber,
                    "Hard-coded credential in added line",
                    "A secret-like value is assigned a literal string: `" + snippet + "`.",
                    "Move the value to an environment variable or secret store and never commit real credentials."));
        }
        if (increment(perRuleCounts, Rule.DANGEROUS_EXEC, !commentLine && DANGEROUS_EXEC.matcher(content).find())) {
            findings.add(rule("DANGEROUS_EXEC", "SECURITY", FindingSeverity.HIGH, file, lineNumber,
                    "Dynamic code execution detected",
                    "`eval`, `exec` or `new Function` executes attacker-controlled input if any part of the value is user supplied: `" + snippet + "`.",
                    "Replace dynamic execution with explicit parsing or a safe interpreter/parametric API."));
        }
        if (increment(perRuleCounts, Rule.SQL_INJECTION_RISK, !commentLine
                && (SQL_CONCAT_LITERAL.matcher(content).find() || SQL_EXECUTION_CONCAT.matcher(content).find()))) {
            findings.add(rule("SQL_INJECTION_RISK", "SECURITY", FindingSeverity.HIGH, file, lineNumber,
                    "SQL query built with string concatenation",
                    "A SQL statement is assembled with `+`, which enables SQL injection when values come from user input: `" + snippet + "`.",
                    "Use prepared statements with bound parameters (or a JPA Criteria/parameterised query)."));
        }
        if (increment(perRuleCounts, Rule.WEAK_CRYPTO, !commentLine && WEAK_CRYPTO.matcher(content).find())) {
            findings.add(rule("WEAK_CRYPTO", "SECURITY", FindingSeverity.MEDIUM, file, lineNumber,
                    "Weak cryptographic primitive referenced",
                    "MD5, SHA-1, DES or ECB mode are considered broken for security purposes: `" + snippet + "`.",
                    "Use SHA-256+ for hashing, bcrypt/argon2 for passwords, and AES-GCM for symmetric encryption."));
        }
        if (increment(perRuleCounts, Rule.SWALLOWED_EXCEPTION, !commentLine && SWALLOWED_EXCEPTION.matcher(content).find())) {
            findings.add(rule("SWALLOWED_EXCEPTION", "BUG_RISK", FindingSeverity.MEDIUM, file, lineNumber,
                    "Exception swallowed by an empty catch block",
                    "An empty catch block hides failures and makes production issues hard to diagnose: `" + snippet + "`.",
                    "Log the exception with context or rethrow a meaningful domain error."));
        }
        if (increment(perRuleCounts, Rule.TODO_FIXME, TODO_MARKER.matcher(content).find())) {
            findings.add(rule("TODO_FIXME", "MAINTAINABILITY", FindingSeverity.LOW, file, lineNumber,
                    "Unresolved TODO/FIXME marker added",
                    "The change introduces a follow-up marker: `" + snippet + "`.",
                    "Resolve the item before merging or link it to a tracked issue with an owner."));
        }
        if (increment(perRuleCounts, Rule.DEBUG_STATEMENT, !commentLine && DEBUG_STATEMENT.matcher(content).find())) {
            findings.add(rule("DEBUG_STATEMENT", "MAINTAINABILITY", FindingSeverity.LOW, file, lineNumber,
                    "Debug print left in added code",
                    "Debug output can leak sensitive data and adds noise in production: `" + snippet + "`.",
                    "Use a structured logger at an appropriate level, or remove the statement."));
        }
    }

    private static boolean increment(int[] counts, Rule rule, boolean matched) {
        if (!matched) {
            return false;
        }
        if (counts[rule.ordinal()] >= MAX_FINDINGS_PER_RULE_PER_PR) {
            return false;
        }
        counts[rule.ordinal()]++;
        return true;
    }

    private static ReviewFinding rule(String ruleId, String category, FindingSeverity severity,
                                      String filePath, Integer lineNumber, String title, String description, String suggestion) {
        return new ReviewFinding(ruleId, category, severity, FindingSource.RULE, filePath, lineNumber,
                title, description, suggestion);
    }

    private static String snippet(String content) {
        String singleLine = content.replaceAll("\\s+", " ").trim();
        String masked = singleLine.replaceAll("(AKIA)[0-9A-Z]{16}", "$1****************");
        if (masked.length() > 140) {
            return masked.substring(0, 137) + "...";
        }
        return masked;
    }

    private enum Rule {
        SECRET_HARDCODED,
        DANGEROUS_EXEC,
        SQL_INJECTION_RISK,
        WEAK_CRYPTO,
        SWALLOWED_EXCEPTION,
        TODO_FIXME,
        DEBUG_STATEMENT
    }

    public record Analysis(List<ReviewFinding> findings, int filesChanged, int addedLines) {
    }
}
