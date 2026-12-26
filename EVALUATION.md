# Evaluation evidence

Verification date: 2026-12-26. These results describe the local Windows deployment, not a publicly hosted deployment or a guaranteed evaluator score.

## Completed checks

| Check | Result |
| --- | --- |
| Maven reactor `verify`, Java 21, PostgreSQL integration enabled | PASS: 46 tests, 0 failures, 0 errors, 0 skipped |
| Dispatch PostgreSQL integration suite | PASS: 9 cases within the Java total |
| Python simulator regression/invariant tests | PASS: 3 tests, including ambiguous GPS retry handling |
| React production build | PASS; updated bundle served successfully from port 5173 |
| Backend health | Gateway, six services, and dispatch worker reported UP |
| Live smoke with `CHECK_OFFLINE=true` and `REQUIRE_AI_PROVIDER=gemini` | PASS: auth/roles, rate limits, validation, idempotency, payment gating, illegal transitions, forged/replayed webhook rejection, dispatch, WebSocket/ETA, grounded Gemini answers, 61-second rider silence, delivery capacity release |
| Required HTTP endpoints | All 11 checked paths present in running OpenAPI documents |
| Required support tools | `get_order`, `get_tracking`, `get_delay_evidence` unchanged |
| Candidate publication scan | No known private `.env` values or detected credential signatures in publishable files; excluded files verified with Git ignore rules |

The full Java run used the local disposable-schema PostgreSQL integration mode. Tests created and dropped their own schemas. Raw local logs stay in ignored `.cache/` and are not published because runtime logs may contain operational data.

## Load-test verification

The initial 300-order / 100-rider run stopped early after a simulator retry defect: an ambiguous HTTP timeout caused the same GPS session/sequence to be resent, and the server correctly returned `STALE_LOCATION`. The run created 300 orders but delivered only 24 before stopping; it is not a passing performance result.

The simulator now tolerates that specific replay only after an ambiguous transport failure for a single-writer location session. Fresh stale pings and unrelated conflicts still fail. A regression test covers the distinction. Assignment-count and capacity audits remain unchanged.

Corrected run: **PASS**. All 300 orders were created and delivered with 100 moving riders in **77.39 seconds**, within the shared 120-second deadline. Final assignment and rider-capacity audits reported **zero errors**. The command used `--lat 19.0760 --lng 72.8777` to separate its riders from existing browser actors; all other evaluation parameters were unchanged.

Reproduction commands:

```powershell
.\mvnw.cmd verify
python -m unittest discover -s scripts -p "test_*.py"
$env:CHECK_OFFLINE='true'
$env:REQUIRE_AI_PROVIDER='gemini'
node scripts/live-smoke.mjs
python scripts/simulator.py --orders 300 --riders 100 --duration 120
python scripts/check-publication.py
```

Run performance evaluation on a fresh deployment. Optional simulator `--lat` and `--lng` separate its actors from an interactive demo; they do not relax deadlines or safety checks. The default 200-order / 100-rider profile remains available.

## Submission gates still requiring confirmation

- GitHub API confirmed `PratimaPrit/Test-repo-live` is public and was created at `2026-12-26T15:36:37Z` (21:06:37 IST). The brief-unlock timestamp was not supplied, so the ordering has not been independently verified.
- No public live URL is configured. Localhost availability does not satisfy the public incognito requirement.
- Cashfree merchant integration has not been exercised against a real merchant account. The required signed mock provider is verified separately.
- Repository publication is pending authenticated Git access and writable Git metadata. The prepared publication script scans staged files and reachable history before pushing; no force push is used.
- `Project_Description.docx`, actual `.env` credentials, local databases, logs, caches, and dependencies are excluded from publication.

## Public incognito acceptance check

After deploying to an HTTPS host, open the public URL in an incognito window without existing cookies. Verify initial page/assets load, create evaluation actors, create/pay/accept/ready an order, accept a rider offer within 30 seconds, connect tracking, observe location/ETA updates, ask support, and complete delivery. Confirm the browser uses public API/WebSocket URLs and no API key or JWT is embedded in static assets. This check has not yet been performed on a public deployment.
