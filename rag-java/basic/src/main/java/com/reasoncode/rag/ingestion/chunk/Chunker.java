package com.reasoncode.rag.ingestion.chunk;

import java.util.List;

import com.reasoncode.rag.domain.Chunk;
import com.reasoncode.rag.domain.Section;

// =====================================================================
// STAGE 4 of 5: CHUNK (port)
// Turns the sections of ONE document into size-bounded chunks with stable IDs.
// =====================================================================
public interface Chunker {

    List<Chunk> chunk(List<Section> sectionsOfOneDocument);
}
