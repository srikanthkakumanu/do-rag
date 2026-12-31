package com.reasoncode.rag.infrastructure.pgvector;

import java.util.ArrayList;
import java.util.List;

import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;

/** Hand-written VectorStore stub. It records the calls and returns whatever the test sets in {@code results}. */
final class RecordingVectorStore implements VectorStore {

    final List<Document> added = new ArrayList<>();
    final List<Filter.Expression> filterDeletes = new ArrayList<>();
    final List<String> idDeletes = new ArrayList<>();
    final List<SearchRequest> requests = new ArrayList<>();
    List<Document> results = List.of();

    @Override
    public void add(List<Document> documents) {
        added.addAll(documents);
    }

    @Override
    public void delete(List<String> ids) {
        idDeletes.addAll(ids);
    }

    @Override
    public void delete(Filter.Expression filterExpression) {
        filterDeletes.add(filterExpression);
    }

    @Override
    public List<Document> similaritySearch(SearchRequest request) {
        requests.add(request);
        return results;
    }
}
