# Corpus attribution

`corpus/kubernetes/` contains Markdown pages from the official Kubernetes documentation
(<https://kubernetes.io/docs/>), taken from the `content/en/docs/` directory of
<https://github.com/kubernetes/website> at commit `38552b318453cbf9e282f36262a6f163bb7a8017`
(27 Nov 2026). Sections included: `concepts/`, `tasks/configure-pod-container/` and
`tutorials/kubernetes-basics/`.

The Kubernetes documentation is © The Kubernetes Authors and is licensed under the
[Creative Commons Attribution 4.0 International licence (CC BY 4.0)](https://creativecommons.org/licenses/by/4.0/).
The files are unmodified; this project parses them at ingestion time (Hugo shortcodes are turned
into plain text, links into their text) and every answer links back to the page on kubernetes.io.
