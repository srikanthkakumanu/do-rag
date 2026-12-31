package com.reasoncode.rag.ingestion.load;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;

import org.springframework.stereotype.Component;

import com.reasoncode.rag.config.RagProperties;
import com.reasoncode.rag.domain.RawDocument;

// =====================================================================
// STAGE 1 of 5: LOAD (adapter)
// Reads every *.md file in rag.corpus-path. docId is the file name without ".md".
// =====================================================================
@Component
public class MarkdownDirectoryLoader implements DocumentLoader {

    private static final String MARKDOWN_SUFFIX = ".md";

    private final Path corpusPath;

    public MarkdownDirectoryLoader(RagProperties properties) {
        this.corpusPath = properties.corpusPath();
    }

    @Override
    public List<RawDocument> load() {
        if (!Files.isDirectory(corpusPath)) {
            throw new IllegalStateException("Corpus directory not found: " + corpusPath);
        }
        try (Stream<Path> files = Files.list(corpusPath)) {
            return files
                    .filter(p -> p.getFileName().toString().endsWith(MARKDOWN_SUFFIX))
                    .sorted()
                    .map(MarkdownDirectoryLoader::readOne)
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to list corpus directory", e);
        }
    }

    private static RawDocument readOne(Path file) {
        try {
            String text = Files.readString(file, StandardCharsets.UTF_8);
            String name = file.getFileName().toString();
            String docId = name.substring(0, name.length() - MARKDOWN_SUFFIX.length());
            return new RawDocument(docId, sha256Hex(text), text);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read corpus file " + file.getFileName(), e);
        }
    }

    static String sha256Hex(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
