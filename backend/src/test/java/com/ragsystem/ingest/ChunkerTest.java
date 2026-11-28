package com.ragsystem.ingest;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ChunkerTest {

    private final Chunker chunker = new Chunker(300, 500, 60);

    @Test
    void tracksHeadingPath() {
        List<Chunker.Chunk> cs = chunker.split("Guide", "Intro text.\n\n## Install\n\nStep one.\n\n### Linux\n\nUse apt.\n\n## Use\n\nRun it.");
        assertThat(cs).extracting(Chunker.Chunk::headingPath)
                .containsExactly("Guide", "Guide > Install", "Guide > Install > Linux", "Guide > Use");
        assertThat(cs).extracting(Chunker.Chunk::ordinal).containsExactly(0, 1, 2, 3);
    }

    @Test
    void packsParagraphsUpToTargetWithOverlap() {
        String para = "Sentence number %d is here to fill space. It has two parts.";
        StringBuilder md = new StringBuilder();
        for (int i = 0; i < 20; i++) {
            md.append(para.formatted(i)).append("\n\n");
        }
        List<Chunker.Chunk> cs = chunker.split("T", md.toString());
        assertThat(cs.size()).isGreaterThan(3);
        assertThat(cs).allSatisfy(c -> assertThat(c.content().length()).isLessThanOrEqualTo(500 + 60 + 2));
        // the start of each chunk repeats the end of the previous one
        String tail = cs.get(0).content().substring(cs.get(0).content().length() - 20);
        assertThat(cs.get(1).content()).contains(tail.strip());
    }

    @Test
    void neverSplitsInsideACodeFence() {
        String code = "```yaml\n" + "key: value\n\n".repeat(15) + "```";
        List<Chunker.Chunk> cs = new Chunker(200, 2000, 50).split("T", "Before.\n\n" + code + "\n\nAfter.");
        // one chunk holds the whole block; no chunk holds an opening fence without its closing one
        assertThat(cs).anySatisfy(c -> assertThat(c.content()).contains(code.strip()));
        assertThat(cs).allSatisfy(c -> assertThat(c.content().split("```", -1).length % 2).isEqualTo(1));
    }

    @Test
    void headingsInsideCodeFencesAreNotHeadings() {
        List<Chunker.Chunk> cs = chunker.split("T", "Text.\n\n```\n# not a heading\n```");
        assertThat(cs).extracting(Chunker.Chunk::headingPath).containsOnly("T");
    }

    @Test
    void hardSplitsOversizedBlocks() {
        String huge = "word ".repeat(400);
        List<Chunker.Chunk> cs = chunker.split("T", huge);
        assertThat(cs.size()).isGreaterThan(3);
        assertThat(cs).allSatisfy(c -> assertThat(c.content().length()).isLessThanOrEqualTo(500 + 60 + 2));
    }
}
