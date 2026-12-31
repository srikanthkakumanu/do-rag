package com.reasoncode.rag.ingestion.split;

import java.util.List;

import com.reasoncode.rag.domain.RawDocument;
import com.reasoncode.rag.domain.Section;

// =====================================================================
// STAGE 3 of 5: SPLIT (port)
// Divides a scrubbed document into sections by Markdown heading.
// =====================================================================
public interface DocumentSplitter {

    List<Section> split(RawDocument document);
}
