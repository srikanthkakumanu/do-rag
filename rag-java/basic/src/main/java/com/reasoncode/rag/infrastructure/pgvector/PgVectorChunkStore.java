package com.reasoncode.rag.infrastructure.pgvector;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.reasoncode.rag.domain.Chunk;
import com.reasoncode.rag.ingestion.store.ChunkStore;

// =====================================================================
// STAGE 5 of 5: STORE (PostgreSQL + pgvector adapter)
// The idempotency check is a plain SQL lookup on the stored metadata, so it makes no
// embedding call. Writing embeds each chunk with the configured OpenAI embedding model.
// Metadata: chunk_id, doc_id, content_hash, heading_path. No card data is stored here.
// =====================================================================
@Component
public class PgVectorChunkStore implements ChunkStore {

    private static final Pattern SAFE_IDENTIFIER = Pattern.compile("[A-Za-z_][A-Za-z0-9_]{0,62}");

    private final VectorStore vectorStore;
    private final JdbcTemplate jdbc;
    private final String currentSql;

    public PgVectorChunkStore(VectorStore vectorStore, JdbcTemplate jdbc,
                              @Value("${spring.ai.vectorstore.pgvector.table-name:rag_chunks}") String tableName) {
        // The table name is part of the SQL text, so only a plain identifier is accepted.
        if (!SAFE_IDENTIFIER.matcher(tableName).matches()) {
            throw new IllegalArgumentException("spring.ai.vectorstore.pgvector.table-name must be a plain identifier");
        }
        this.vectorStore = vectorStore;
        this.jdbc = jdbc;
        this.currentSql = "SELECT EXISTS (SELECT 1 FROM " + tableName
                + " WHERE metadata->>'doc_id' = ? AND metadata->>'content_hash' = ?)";
    }

    @Override
    public boolean isCurrent(String docId, String contentHash) {
        Boolean found = jdbc.queryForObject(currentSql, Boolean.class, docId, contentHash);
        return Boolean.TRUE.equals(found);
    }

    @Override
    public int replaceDocument(String docId, String contentHash, List<Chunk> chunks) {
        Filter.Expression docFilter = new FilterExpressionBuilder().eq("doc_id", docId).build();
        vectorStore.delete(docFilter);

        List<Document> docs = chunks.stream()
                .map(c -> new Document(c.chunkId(), c.text(), Map.of(
                        "chunk_id", c.chunkId(),
                        "doc_id", docId,
                        "content_hash", contentHash,
                        "heading_path", c.headingPath())))
                .toList();
        if (!docs.isEmpty()) {
            vectorStore.add(docs);
        }
        return docs.size();
    }
}
