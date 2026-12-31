package com.reasoncode.rag.ingestion.load;

import java.util.List;

import com.reasoncode.rag.domain.RawDocument;

// =====================================================================
// STAGE 1 of 5: LOAD
// Reads corpus files into RawDocument. Does nothing else.
// =====================================================================
public interface DocumentLoader {

    List<RawDocument> load();
}
