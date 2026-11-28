"""A stand-in for the OpenAI API, for local development and CI only. It needs no key and costs nothing.

- /v1/embeddings: hashed bag-of-words vectors (batch input supported). Similar wording gives similar
  vectors, so dense retrieval behaves like a crude keyword search, nothing like a real embedding model.
- /v1/chat/completions: deterministic stand-ins for the three prompts the app sends:
  answer  -> the passage sentence with the most word overlap with the question, cited, or the
             abstention sentence when nothing overlaps enough
  rerank  -> passages ordered by word overlap
  judge   -> every claim counted as supported
Numbers measured against this server test the plumbing, not answer quality.

Usage: python3 server.py [port]   (default 9998); point OPENAI_BASE_URL at http://127.0.0.1:<port>
"""
import hashlib, json, math, re, sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

STOP = set("a an the of to in on for and or is are be by with what which how do does i my can when why who it its that this as at from if not".split())
ABSTAIN = "I don't know based on the Kubernetes documentation."

def words(t):
    return [w for w in re.sub(r"[^a-z0-9]+", " ", t.lower()).split() if w not in STOP]

def embed(text, dims):
    v = [0.0] * dims
    for w in words(text):
        v[int(hashlib.md5(w.encode()).hexdigest(), 16) % dims] += 1.0
    n = math.sqrt(sum(x * x for x in v)) or 1.0
    return [x / n for x in v]

def passages(prompt):
    body = prompt.split("Passages:", 1)[-1].split("\nQuestion:", 1)[0]
    parts = re.split(r"\n\[(\d+)\] ", "\n" + body)
    return [(int(parts[i]), parts[i + 1]) for i in range(1, len(parts) - 1, 2)]

def question(prompt):
    m = re.search(r"Question: (.*?)(\n|$)", prompt)
    return m.group(1) if m else ""

def overlap(q, t):
    return len(set(words(q)) & set(words(t)))

class H(BaseHTTPRequestHandler):
    def log_message(self, *a): pass

    def do_POST(self):
        body = json.loads(self.read_body())
        if self.path.endswith("/embeddings"):
            inputs = body["input"] if isinstance(body["input"], list) else [body["input"]]
            dims = body.get("dimensions", 1536)
            toks = sum(len(t.split()) for t in inputs)
            return self.reply({"object": "list", "model": body["model"],
                               "data": [{"object": "embedding", "index": i, "embedding": embed(t, dims)} for i, t in enumerate(inputs)],
                               "usage": {"prompt_tokens": toks, "total_tokens": toks}})
        system = body["messages"][0]["content"]
        prompt = body["messages"][-1]["content"]
        q = question(prompt)
        if system.startswith("You rank documentation passages"):
            ps = passages(prompt)
            order = sorted(ps, key=lambda p: (-overlap(q, p[1]), p[0]))
            text = json.dumps([n for n, t in order if overlap(q, t) > 0])
        elif system.startswith("You check whether an answer"):
            text = json.dumps({"claims": 1, "supported": 1, "unsupported": []})
        else:
            best, best_n, best_score = None, None, 0
            for n, t in passages(prompt):
                for s in re.split(r"(?<=[.!?])\s+|\n+", t):
                    sc = overlap(q, s)
                    if sc > best_score and len(s) > 20:
                        best, best_n, best_score = s.strip(), n, sc
            text = f"{best} [{best_n}]" if best and best_score >= 2 else ABSTAIN
        pt = (len(system) + len(prompt)) // 4
        self.reply({"id": "mock", "object": "chat.completion", "created": 1, "model": body["model"],
                    "choices": [{"index": 0, "message": {"role": "assistant", "content": text}, "finish_reason": "stop"}],
                    "usage": {"prompt_tokens": pt, "completion_tokens": len(text) // 4 + 1, "total_tokens": pt + len(text) // 4 + 1}})

    def read_body(self):
        if self.headers.get("Content-Length"):
            return self.rfile.read(int(self.headers["Content-Length"]))
        raw = b""  # chunked transfer encoding
        while True:
            size = int(self.rfile.readline().strip(), 16)
            if size == 0:
                self.rfile.readline()
                return raw
            raw += self.rfile.read(size)
            self.rfile.readline()

    def reply(self, obj):
        data = json.dumps(obj).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

if __name__ == "__main__":
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 9998
    ThreadingHTTPServer(("127.0.0.1", port), H).serve_forever()
