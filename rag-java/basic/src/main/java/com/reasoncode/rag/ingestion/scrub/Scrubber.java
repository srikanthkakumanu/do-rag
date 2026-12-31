package com.reasoncode.rag.ingestion.scrub;

// =====================================================================
// STAGE 2 of 5: SCRUB (port)
// Removes card data and personal data. Used for corpus text at ingestion
// and for every user question before retrieval or the LLM call.
// =====================================================================
public interface Scrubber {

    String scrub(String text);
}
