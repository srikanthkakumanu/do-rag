package com.reasoncode.rag.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The domain layer must not depend on Spring or Spring AI (see .claude/rules/java-ddd.md). */
class DomainBoundaryTest {

    private static final Path DOMAIN_SOURCES = Path.of("src/main/java/com/reasoncode/rag/domain");

    @Test
    @DisplayName("no domain source file imports org.springframework")
    void domainHasNoSpringImports() throws IOException {
        List<String> offenders;
        try (Stream<Path> files = Files.walk(DOMAIN_SOURCES)) {
            offenders = files
                    .filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> hasSpringImport(p))
                    .map(p -> p.getFileName().toString())
                    .toList();
        }
        assertThat(offenders).as("domain files importing Spring").isEmpty();
    }

    private static boolean hasSpringImport(Path file) {
        try {
            return Files.readAllLines(file, StandardCharsets.UTF_8).stream()
                    .anyMatch(line -> line.startsWith("import org.springframework"));
        } catch (IOException e) {
            throw new IllegalStateException("cannot read " + file.getFileName(), e);
        }
    }
}
