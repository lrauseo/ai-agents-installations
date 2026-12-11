"""Run against a dedicated demo project on a trusted internal network; writes test fixtures."""
import os,json,uuid
from urllib.request import Request,urlopen
from urllib.error import HTTPError

base=os.environ.get("CONTEXT_API_URL","http://context-api:8080").rstrip("/")
project=os.environ.get("SMOKE_PROJECT","demo")
revision="smoke-"+uuid.uuid4().hex
def call(op, data, write=False, token=None):
    token=token or os.environ["CONTEXT_WRITE_TOKEN" if write else "CONTEXT_READ_TOKEN"]
    req=Request(base+"/v1/"+op,data=json.dumps({"project":project,"revision":revision,**data}).encode(),
                headers={"Authorization":"Bearer "+token,"Content-Type":"application/json"},method="POST")
    with urlopen(req,timeout=45) as response: return json.load(response)
def denied(op,data,token,status):
    try: call(op,data,token=token)
    except HTTPError as exc: assert exc.code==status,exc.code
    else: raise AssertionError("unexpected authorized call")
assert call("get_project_context",{"query":"Keycloak"})["results"]==[]
denied("ingest_document",{},os.environ["CONTEXT_READ_TOKEN"],401)
payload={"source":"fixture","key":"auth","text":"Keycloak gateway OAuth2 test fixture","approved":True}
assert call("ingest_document",payload,True)["stored"]
a=call("get_project_context",{"query":"Keycloak"})
assert any("Keycloak" in x["excerpt"] for x in a["results"])
assert call("get_project_context",{"query":"Keycloak"})["cache_hit"],"Redis cache not working"
assert call("ingest_document",{**payload,"text":"Keycloak updated fixture"},True)["stored"]
a=call("get_project_context",{"query":"Keycloak"})
assert not a["cache_hit"] and "updated" in a["results"][0]["excerpt"]
logs=call("analyze_service_logs",{"logs":"ERROR token=demoSecret\nERROR token=demoSecret"})
assert logs["groups"][0]["count"]==2 and "demoSecret" not in str(logs)
ev={"source":"fixture","text":"synthetic test result","command":"mvn test","environment":"jdk17","workspace":"a"*64,"status":"PASS","tests":1,"exit_code":0,"approved":True}
assert call("save_test_evidence",ev,True)["stored"]
assert call("get_test_evidence",ev)["found"]
assert not call("get_test_evidence",{**ev,"workspace":"b"*64})["found"]
print("Smoke passed; synthetic fixtures remain in demo revision "+revision)
