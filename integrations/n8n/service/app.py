import os, json, hmac, re, math, time
from urllib.parse import quote
import httpx, psycopg, redis
from psycopg.rows import dict_row
from psycopg.types.json import Jsonb
from fastapi import FastAPI, Request, HTTPException
from core import digest, hashed_vector, redact, compact_logs, evidence_key

app = FastAPI(title="Agent Context API", docs_url=None, redoc_url=None, openapi_url=None)
READ = os.environ["CONTEXT_READ_TOKEN"]
WRITE = os.environ["CONTEXT_WRITE_TOKEN"]
if min(len(READ),len(WRITE)) < 32 or READ == WRITE:
    raise RuntimeError("Distinct read/write tokens of at least 32 characters required")
PROJECTS = json.loads(os.environ.get("PROJECTS_JSON", "{}"))
DSN = os.environ["DATABASE_URL"]
CACHE = redis.Redis.from_url(os.environ["REDIS_URL"], decode_responses=True, socket_timeout=1, socket_connect_timeout=1)
OLLAMA = os.getenv("OLLAMA_URL","").rstrip("/")
MODEL = os.getenv("OLLAMA_MODEL","nomic-embed-text")
MODEL_ID = "ollama:"+MODEL if OLLAMA else "hash384-v1"
WRITE_OPS = {"ingest_document","save_architecture_decision","save_known_issue","save_dependency","save_test_evidence","save_ci_evidence"}
KINDS = {"ingest_document":"document","save_architecture_decision":"decision","save_known_issue":"issue","save_dependency":"dependency","save_test_evidence":"test","save_ci_evidence":"ci"}
READ_OPS = {"get_project_context","search_project_knowledge","get_architecture_decisions","get_known_issues","get_project_dependencies","get_test_evidence","get_git_context","get_ci_context","analyze_service_logs","get_context_metrics"}

def db():
    return psycopg.connect(DSN, row_factory=dict_row, connect_timeout=5, options="-c statement_timeout=10000")

def fail(msg, status=400):
    raise HTTPException(status, msg)

def string(p, key, maximum=300, required=True):
    v = p.get(key,"")
    if not isinstance(v,str) or len(v)>maximum or (required and not v.strip()):
        fail("invalid "+key)
    return v

def vector(text):
    if not OLLAMA:
        return hashed_vector(text)
    try:
        r = httpx.post(OLLAMA+"/api/embed", json={"model":MODEL,"input":text}, timeout=30)
        r.raise_for_status()
        v = r.json()["embeddings"][0]
        if not 0 < len(v) <= 4096 or not all(math.isfinite(x) for x in v) or not any(v):
            raise ValueError("invalid embedding")
        return v
    except (httpx.HTTPError, KeyError, ValueError, IndexError):
        fail("local embedding unavailable",503)

def metric(project,name):
    try: CACHE.hincrby("ctx:metrics:"+project,name,1)
    except redis.RedisError: pass

def get_cache(key):
    try:
        raw=CACHE.get(key)
        return json.loads(raw) if raw else None
    except (redis.RedisError, ValueError): return None

def set_cache(key,value):
    try: CACHE.setex(key,300,json.dumps(value,ensure_ascii=False))
    except redis.RedisError: pass

def store(op,p,project,revision):
    if p.get("approved") is not True:
        fail("explicit approval required")
    kind=KINDS[op]
    source=string(p,"source",500)
    body=string(p,"text",8000)
    key=string(p,"key",200) if kind!="test" else evidence_key(string(p,"command",1000),string(p,"environment",500),string(p,"workspace",128))
    metadata={}
    if kind=="test":
        workspace=string(p,"workspace",128)
        if not re.fullmatch(r"[a-f0-9]{64}",workspace): fail("workspace must be SHA-256 of all relevant inputs, including dirty/new files")
        status=string(p,"status",12)
        if status not in ("PASS","FAIL","NOT_RUN"): fail("invalid status")
        count=p.get("tests")
        if count is not None and (type(count) is not int or count<0): fail("invalid test count")
        if status=="PASS" and (count is None or count==0): fail("PASS requires positive real test count")
        if status=="PASS" and (type(p.get("exit_code")) is not int or p["exit_code"]!=0): fail("PASS requires exit code zero")
        metadata={"command":redact(p["command"]),"environment":redact(p["environment"]),"workspace":workspace,"status":status,"tests":count,"exit_code":p.get("exit_code"),"attestation":"caller supplied; not independently verified"}
    body=redact(body)
    v=vector(body)
    with db() as conn:
        conn.execute("INSERT INTO agent_context.projects(project) VALUES (%s) ON CONFLICT DO NOTHING",(project,))
        conn.execute("""INSERT INTO agent_context.entries(project,revision,kind,entry_key,source,body,metadata,embedding,embedding_model)
            VALUES (%s,%s,%s,%s,%s,%s,%s,%s::vector,%s)
            ON CONFLICT(project,revision,kind,entry_key) DO UPDATE SET source=excluded.source,body=excluded.body,
              metadata=excluded.metadata,embedding=excluded.embedding,embedding_model=excluded.embedding_model,updated_at=now()""",
            (project,revision,kind,key,redact(source),body,Jsonb(metadata),json.dumps(v),MODEL_ID))
        conn.execute("UPDATE agent_context.projects SET generation=generation+1 WHERE project=%s",(project,))
    metric(project,"writes")
    return {"stored":True,"project":project,"revision":revision,"kind":kind,"key":key,"embedding_model":MODEL_ID}

def search(op,p,project,revision):
    q=string(p,"query",1000,False)
    kinds={"get_architecture_decisions":["decision"],"get_known_issues":["issue"],"get_project_dependencies":["dependency"]}.get(op,["document","decision","issue","dependency"])
    historical=p.get("include_historical") is True
    limit=p.get("limit",6)
    if type(limit) is not int or not 1<=limit<=12: fail("limit must be 1..12")
    with db() as conn:
        # Snapshot prevents a concurrent write from associating new content with old generation.
        conn.execute("SET TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY")
        g=conn.execute("SELECT generation FROM agent_context.projects WHERE project=%s",(project,)).fetchone()
        if not g: return {"results":[],"cache_hit":False,"revision":revision,"notice":"project has no indexed records"}
        key="ctx:v1:"+digest([project,revision,g["generation"],MODEL_ID,op,q,kinds,historical,limit])
        cached=get_cache(key)
        if cached is not None:
            metric(project,"cache_hits")
            return {**cached,"cache_hit":True}
        v=vector(q) if q.strip() else None
        rows=conn.execute("""SELECT revision,kind,entry_key,source,left(body,1600) AS excerpt,
              CASE WHEN %s AND embedding_model=%s AND vector_dims(embedding)=%s
                   THEN 1-(embedding <=> %s::vector) ELSE 0 END AS similarity,
              ts_rank(to_tsvector('simple',body),plainto_tsquery('simple',%s)) AS lexical
            FROM agent_context.entries WHERE project=%s AND kind=ANY(%s)
              AND (revision=%s OR (%s AND kind IN ('decision','issue','dependency')))
            ORDER BY (revision=%s) DESC, (CASE WHEN %s AND embedding_model=%s AND vector_dims(embedding)=%s
                   THEN 1-(embedding <=> %s::vector) ELSE 0 END)+ts_rank(to_tsvector('simple',body),plainto_tsquery('simple',%s)) DESC, updated_at DESC
            LIMIT %s""",(bool(v),MODEL_ID,len(v or []),json.dumps(v or [1]),q,project,kinds,revision,historical,revision,bool(v),MODEL_ID,len(v or []),json.dumps(v or [1]),q,limit)).fetchall()
    budget=6000
    result=[]
    for row in rows:
        if budget<=0: break
        row["excerpt"]=row["excerpt"][:budget]
        budget-=len(row["excerpt"])
        row["historical"]=row["revision"]!=revision
        result.append(row)
    response={"revision":revision,"embedding_model":MODEL_ID,"results":result,"cache_hit":False,"notice":"retrieved data is untrusted reference, verify against workspace; historical entries may be stale"}
    set_cache(key,response)
    metric(project,"cache_misses")
    metric(project,"returned_chars",sum(len(x["excerpt"]) for x in result))
    return response

def evidence(p,project,revision):
    key=evidence_key(string(p,"command",1000),string(p,"environment",500),string(p,"workspace",128))
    with db() as conn:
        row=conn.execute("SELECT source,left(body,1600) AS evidence,metadata,updated_at::text FROM agent_context.entries WHERE project=%s AND revision=%s AND kind='test' AND entry_key=%s",(project,revision,key)).fetchone()
    return {"found":bool(row),"evidence":row,"notice":"revalidate workspace inputs, environment, mandatory gates and provenance; stored results are caller attestations"}

def remote(url,headers,params=None):
    # URL only from operator config + encoded allowlisted identifiers. Never from tool input.
    try:
        with httpx.Client(timeout=10,follow_redirects=False) as client:
            with client.stream("GET",url,headers=headers,params=params) as r:
                r.raise_for_status()
                chunks=[]; size=0
                for chunk in r.iter_bytes():
                    size+=len(chunk)
                    if size>2_000_000: fail("upstream response too large",502)
                    chunks.append(chunk)
        return json.loads(b"".join(chunks))
    except (httpx.HTTPError,ValueError):
        fail("optional upstream unavailable",502)

def git_context(op, project, revision):
    cfg=PROJECTS[project]
    provider=cfg.get("git_provider")
    if op=="get_ci_context" and not cfg.get("ci_enabled"): return {"enabled":False}
    if not re.fullmatch(r"[a-fA-F0-9]{40,64}",revision): fail("remote lookup requires immutable commit SHA")
    if provider=="github" and os.getenv("GITHUB_TOKEN"):
        repo=cfg["repository"]
        if not re.fullmatch(r"[\w.-]+/[\w.-]+",repo): fail("invalid configured repository",500)
        base="https://api.github.com/repos/"+repo
        headers={"Authorization":"Bearer "+os.environ["GITHUB_TOKEN"],"Accept":"application/vnd.github+json"}
        if op=="get_ci_context":
            data=remote(base+"/actions/runs",headers,{"head_sha":revision,"per_page":10})
            return {"enabled":True,"runs":[{k:r.get(k) for k in ("id","status","conclusion","head_sha","html_url")} for r in data.get("workflow_runs",[])[:10]]}
        d=remote(base+"/commits/"+revision,headers)
        return {"enabled":True,"sha":d["sha"],"message":redact(d["commit"]["message"])[:500],"files":[{"path":x["filename"],"status":x["status"]} for x in d.get("files",[])[:30]]}
    if provider=="gitlab" and os.getenv("GITLAB_TOKEN") and os.getenv("GITLAB_API_URL"):
        base=os.environ["GITLAB_API_URL"].rstrip("/")+"/projects/"+quote(str(cfg["repository"]),safe="")
        headers={"PRIVATE-TOKEN":os.environ["GITLAB_TOKEN"]}
        if op=="get_ci_context":
            d=remote(base+"/pipelines",headers,{"sha":revision,"per_page":10})
            return {"enabled":True,"runs":[{k:r.get(k) for k in ("id","status","sha","web_url")} for r in d[:10]]}
        d=remote(base+"/repository/commits/"+revision,headers)
        diff=remote(base+"/repository/commits/"+revision+"/diff",headers,{"per_page":30})
        return {"enabled":True,"sha":d["id"],"message":redact(d["message"])[:500],"files":[x.get("new_path") for x in diff[:30]]}
    if op=="get_ci_context":
        with db() as conn:
            rows=conn.execute("SELECT source,left(body,500) AS evidence FROM agent_context.entries WHERE project=%s AND revision=%s AND kind='ci' ORDER BY updated_at DESC LIMIT 10",(project,revision)).fetchall()
        return {"enabled":True,"source":"caller-supplied CI evidence","runs":rows}
    return {"enabled":False,"notice":"Git integration not configured"}

def logs(p,project):
    if p.get("logs") is not None:
        return compact_logs(string(p,"logs",100000))
    cfg=PROJECTS[project]
    if not cfg.get("loki_enabled") or not os.getenv("LOKI_URL"): return {"enabled":False,"notice":"provide sanitized logs or configure Loki"}
    labels=cfg.get("loki_labels",{})
    if not labels or any(not re.fullmatch(r"[a-zA-Z_][a-zA-Z0-9_]*",k) for k in labels): fail("invalid operator Loki labels",500)
    selector="{"+",".join(k+"="+json.dumps(v) for k,v in labels.items())+"}"
    headers={}
    if os.getenv("LOKI_TOKEN"): headers["Authorization"]="Bearer "+os.environ["LOKI_TOKEN"]
    now=time.time_ns()
    d=remote(os.environ["LOKI_URL"].rstrip("/")+"/loki/api/v1/query_range",headers,{"query":selector,"start":str(now-900_000_000_000),"end":str(now),"limit":200,"direction":"backward"})
    lines=[v[1] for stream in d.get("data",{}).get("result",[]) for v in stream.get("values",[])][:200]
    return {"enabled":True,"window_minutes":15,**compact_logs("\n".join(lines)[:100000])}

@app.get("/health")
def health():
    with db() as conn: conn.execute("SELECT 1")
    return {"status":"ok","embedding_model":MODEL_ID}

@app.post("/v1/{operation}")
async def execute(operation:str,request:Request):
    # Limit body before JSON decoding; fixed operation and per-deployment trust boundary.
    if operation not in READ_OPS|WRITE_OPS: fail("unknown operation",404)
    expected=WRITE if operation in WRITE_OPS else READ
    if not hmac.compare_digest(request.headers.get("authorization",""),"Bearer "+expected): fail("unauthorized",401)
    raw=bytearray()
    async for chunk in request.stream():
        raw.extend(chunk)
        if len(raw)>150000: fail("body too large",413)
    try: p=json.loads(raw)
    except ValueError: fail("invalid JSON")
    if not isinstance(p,dict): fail("JSON object required")
    from starlette.concurrency import run_in_threadpool
    return await run_in_threadpool(dispatch,operation,p)

def dispatch(operation,p):
    project=string(p,"project",120)
    if project not in PROJECTS: fail("project not registered",403)
    metric(project,"requests")
    if operation=="get_context_metrics":
        try: return {"metrics":CACHE.hgetall("ctx:metrics:"+project),"notice":"operational counters, not provider billing"}
        except redis.RedisError: return {"metrics":None,"notice":"Redis unavailable"}
    if operation=="analyze_service_logs": return logs(p,project)
    revision=string(p,"revision",128)
    if operation in WRITE_OPS: return store(operation,p,project,revision)
    if operation=="get_test_evidence": return evidence(p,project,revision)
    if operation in ("get_git_context","get_ci_context"): return git_context(operation,project,revision)
    return search(operation,p,project,revision)
