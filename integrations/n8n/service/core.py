import hashlib, math, re, json
from collections import Counter

def digest(value):
    return hashlib.sha256(json.dumps(value, sort_keys=True, ensure_ascii=False, separators=(',', ':')).encode()).hexdigest()

def hashed_vector(text, dimensions=384):
    # Deterministic lexical vector, NOT semantic embedding.
    values = [0.0] * dimensions
    for token in re.findall(r"\w+", text.casefold()):
        h = hashlib.sha256(token.encode()).digest()
        values[int.from_bytes(h[:4], 'big') % dimensions] += 1 if h[4] % 2 else -1
    norm = math.sqrt(sum(x*x for x in values))
    if not norm:
        values[0] = 1
        return values
    return [x/norm for x in values]

SECRET = re.compile(r'(?i)(authorization\s*[:=]\s*(?:bearer\s+|basic\s+)?|(?:password|passwd|secret|token|api[_-]?key|client[_-]?secret|cookie)\s*[:=]\s*)[^\s,;]+')
JWT = re.compile(r'\beyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\b')
EMAIL = re.compile(r'\b[\w.+-]+@[\w.-]+\.[A-Za-z]{2,}\b')
CPF = re.compile(r'\b(?:\d{3}\.\d{3}\.\d{3}-\d{2}|\d{11})\b')
def redact(text):
    return CPF.sub('[ID]', EMAIL.sub('[EMAIL]', JWT.sub('[JWT]', SECRET.sub(r'\1[REDACTED]', text))))

def compact_logs(text, limit=12):
    lines = text.splitlines()
    selected = [line for line in lines if re.search(r'error|exception|fatal|warn|caused by|failed|timeout', line, re.I)]
    groups = Counter()
    for line in selected:
        s = redact(line)
        s = re.sub(r'\b\d{4}-\d{2}-\d{2}[T ]\d{2}:\d{2}:\d{2}(?:[.,]\d+)?(?:Z|[+-]\d{2}:\d{2})?', '<time>', s)
        s = re.sub(r'\b[0-9a-fA-F]{16,}\b', '<id>', s)
        groups[s[:400]] += 1
    return {'lines': len(lines), 'matching_lines': len(selected), 'distinct_groups': len(groups),
            'groups': [{'sample':s,'count':n} for s,n in groups.most_common(limit)],
            'truncated':len(groups)>limit,'redaction':'best_effort; send only approved sanitized data'}

def evidence_key(command, environment, workspace):
    return digest([command, environment, workspace])
