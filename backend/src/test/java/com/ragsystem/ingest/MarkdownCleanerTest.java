package com.ragsystem.ingest;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MarkdownCleanerTest {

    @Test
    void parsesFrontMatterAndResolvesShortcodes() {
        String raw = """
                ---
                title: "Pod Lifecycle"
                weight: 30
                content_type: concept
                ---
                <!-- overview -->
                A {{< glossary_tooltip text="Pod" term_id="pod" >}} runs on a {{< glossary_tooltip term_id="node" >}}.

                {{< feature-state for_k8s_version="v1.29" state="stable" >}}

                {{< note >}}
                Keep this text.
                {{< /note >}}

                ## {{% heading "prerequisites" %}}

                See [the docs](/docs/concepts/) and ![diagram](/images/x.svg).

                {{% code_sample file="pods/simple-pod.yaml" %}}
                """;
        MarkdownCleaner.Cleaned c = MarkdownCleaner.clean(raw, "fallback");
        assertThat(c.title()).isEqualTo("Pod Lifecycle");
        assertThat(c.frontMatter()).containsEntry("weight", "30");
        assertThat(c.body())
                .contains("A Pod runs on a node.")
                .contains("(feature state: stable since v1.29)")
                .contains("Keep this text.")
                .contains("## Before you begin")
                .contains("See the docs and diagram.")
                .doesNotContain("{{").doesNotContain("<!--").doesNotContain("code_sample").doesNotContain("/docs/");
    }

    @Test
    void fallsBackToPathTitleWithoutFrontMatter() {
        assertThat(MarkdownCleaner.clean("Hello", "pod lifecycle").title()).isEqualTo("pod lifecycle");
    }

    @Test
    void dropsMermaidBlocks() {
        String body = MarkdownCleaner.clean("before\n{{< mermaid >}}\ngraph LR; A-->B\n{{< /mermaid >}}\nafter", "t").body();
        assertThat(body).contains("before").contains("after").doesNotContain("graph LR");
    }
}
