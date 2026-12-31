package com.reasoncode.rag.application;

import com.reasoncode.rag.domain.Answer;

public record AnswerResult(String queryId, Answer answer) {
}
