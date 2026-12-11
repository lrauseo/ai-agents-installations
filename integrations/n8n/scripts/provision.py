"""Create a project and import inactive workflows. No existing workflow is modified."""
import argparse, json, os, pathlib, sys, uuid
from urllib.parse import urlencode, quote, urlparse
from urllib.request import Request, build_opener, HTTPRedirectHandler
from urllib.error import HTTPError

ROOT = pathlib.Path(__file__).resolve().parents[1]
PROJECT_NAME = "AI Agents - Context Platform"
PREFIX = "Agent Context | "
class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None
opener = build_opener(NoRedirect())

def request(method, path, data=None):
    base=os.environ["N8N_URL"].rstrip("/")
    parsed=urlparse(base)
    if parsed.scheme!="https" or not parsed.netloc or parsed.username or parsed.password or parsed.query or parsed.fragment:
        raise SystemExit("N8N_URL must be the trusted HTTPS instance URL")
    headers={"X-N8N-API-KEY":os.environ["N8N_API_KEY"],"Accept":"application/json"}
    if data is not None: headers["Content-Type"]="application/json"
    if method=="POST": headers["Idempotency-Key"]=str(uuid.uuid4())
    req=Request(base+"/api/v1"+path,data=json.dumps(data).encode() if data is not None else None,headers=headers,method=method)
    try:
        with opener.open(req,timeout=40) as res:
            raw=res.read()
            return json.loads(raw) if raw else {}
    except HTTPError as exc:
        raise SystemExit(f"{method} {path.split('?')[0]} failed HTTP {exc.code}; inspect instance/version/permissions. No automatic retry or deletion.") from None

def listing(path, filters=None):
    cursor=None
    seen=set()
    while True:
        params={**(filters or {}),"limit":100}
        if cursor: params["cursor"]=cursor
        result=request("GET",path+"?"+urlencode(params))
        yield from result.get("data",[])
        cursor=result.get("nextCursor")
        if not cursor: return
        if cursor in seen: raise SystemExit("Repeated pagination cursor")
        seen.add(cursor)

def load_workflows():
    paths=sorted((ROOT/"workflows").glob("*.json"))
    return {p.stem:json.loads(p.read_text(encoding="utf-8")) for p in paths}

def verify(workflows):
    for name,w in workflows.items():
        names={n["name"] for n in w["nodes"]}
        if len(names)!=len(w["nodes"]): raise ValueError(name+" duplicate node")
        if w["active"]: raise ValueError(name+" active")
        for origin,conn in w["connections"].items():
            if origin not in names: raise ValueError(origin)
            for outputs in conn.values():
                for edges in outputs:
                    for edge in edges:
                        if edge["node"] not in names: raise ValueError(edge)
        for node in w["nodes"]:
            target=node.get("parameters",{}).get("workflowId",{}).get("value","")
            if target.startswith("REPLACE_WORKFLOW_") and target.removeprefix("REPLACE_WORKFLOW_") not in workflows:
                raise ValueError(name+" unresolved workflow")
    print(f"Validated {len(workflows)} inactive JSON graphs (not n8n runtime).")

def resolve_project():
    explicit=os.environ.get("N8N_PROJECT_ID")
    if explicit:
        project=request("GET","/projects/"+quote(explicit,safe=""))
        print("Using project",project.get("name",""),explicit)
        return explicit
    matches=[p for p in listing("/projects") if p.get("name")==PROJECT_NAME]
    if len(matches)>1: raise SystemExit("Ambiguous project name; set N8N_PROJECT_ID")
    if matches:
        print("Existing project",matches[0]["id"])
        return matches[0]["id"]
    project=request("POST","/projects",{"name":PROJECT_NAME})
    print("Created project",project["id"])
    return project["id"]

def build_payload(w, ids, credentials, project):
    w=json.loads(json.dumps(w))
    for n in w["nodes"]:
        for c in n.get("credentials",{}).values():
            placeholder=c["id"]
            if placeholder not in credentials: raise SystemExit("Missing credential ID for "+placeholder)
            c["id"]=credentials[placeholder]
        target=n.get("parameters",{}).get("workflowId")
        if target and target.get("value","").startswith("REPLACE_WORKFLOW_"):
            target["value"]=ids[target["value"].removeprefix("REPLACE_WORKFLOW_")]
    return {**{k:w[k] for k in ("name","nodes","connections","settings")},"projectId":project}

def main():
    parser=argparse.ArgumentParser()
    parser.add_argument("--project-only",action="store_true")
    parser.add_argument("--dry-run",action="store_true")
    parser.add_argument("--include-write",action="store_true",help="Import writer workflows too; never auto-publish")
    args=parser.parse_args()
    workflows=load_workflows()
    verify(workflows)
    if args.dry_run: return
    project=resolve_project()
    if args.project_only: return
    names=["READ_API","MCP_READ"]+(["WRITE_API","MCP_WRITE"] if args.include_write else [])
    credentials={}
    for name in names:
        # Placeholder names are READ_API_CREDENTIAL, WRITE_API_CREDENTIAL, MCP_READ_CREDENTIAL, MCP_WRITE_CREDENTIAL.
        key="N8N_"+name+"_CREDENTIAL_ID"
        if not os.environ.get(key): raise SystemExit("Set "+key+" to the credential ID in the selected project")
        credentials["REPLACE_"+name+"_CREDENTIAL"]=os.environ[key]
    write=lambda n:n.startswith("save_") or n=="ingest_document" or n=="mcp-write"
    wanted={n:w for n,w in workflows.items() if args.include_write or not write(n)}
    existing=list(listing("/workflows",{"projectId":project}))
    collisions=[w.get("name") for w in existing if w.get("name") in {x["name"] for x in wanted.values()}]
    if collisions:
        raise SystemExit("Existing workflows found; no overwrites. Inspect before resuming: "+", ".join(collisions))
    ids={}
    for name,w in sorted(wanted.items(),key=lambda kv:kv[0].startswith("mcp-")):
        payload=build_payload(w,ids,credentials,project)
        created=request("POST","/workflows",payload)
        ids[name]=created["id"]
        print("Created inactive",name,ids[name],flush=True)
    print(json.dumps({"project_id":project,"workflow_ids":ids},indent=2))
    print("Validate credentials, links and settings in n8n; publish manually only after smoke tests.")
if __name__=="__main__": main()
