package com.ragsystem.eval;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragsystem.ingest.CorpusReader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** The labelled questions (eval/questions.json). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record QuestionSet(String version, String corpusCommit, List<Question> questions) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Question(String id, String question, List<String> gold, List<List<String>> must) {
        public boolean answerable() {
            return gold != null && !gold.isEmpty();
        }

        /** Gold documents as index source ids. */
        public List<String> goldSources() {
            return gold.stream().map(g -> CorpusReader.PREFIX + g).toList();
        }
    }

    public static QuestionSet load(Path file, ObjectMapper json) throws IOException {
        ObjectMapper m = json.copy().setPropertyNamingStrategy(com.fasterxml.jackson.databind.PropertyNamingStrategies.SNAKE_CASE);
        return m.readValue(Files.readAllBytes(file), QuestionSet.class);
    }
}
