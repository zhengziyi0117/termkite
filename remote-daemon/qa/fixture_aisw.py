"""Fake aisw 0.3.14 machine interface. No credentials or native login."""
import json
import sys
from pathlib import Path

root = Path.home()
if sys.argv[1] == "add":
    assert sys.argv[2:] == ["antigravity", "account-2", "--credential-backend", "system-keyring", "--label", "Example"]
    (root / "login").write_text(str(Path(sys.argv[0]).resolve()))
    sys.exit(0)
state = root / "selected"
current = state.read_text() if state.exists() else "account-1"
applied = not (root / "drift").exists()
assert sys.argv[1] == "--non-interactive" and sys.argv[-1] == "--json"
verb, *args = sys.argv[2:-1]
if verb == "list":
    profiles = [
        dict(name="account-1", auth="oauth", label=None),
        dict(name="account-2", auth="oauth", label="Example"),
        dict(name="key", auth="api_key", label=None),
    ]
    if current == "account-3":
        profiles.append(dict(name=current, auth="oauth", label="Third"))
    print(json.dumps({"agy": dict(active=current, profiles=profiles, ignored="PRIVATE")}))
elif verb == "status":
    print(json.dumps([dict(tool="agy", binary_found=True, binary_path="PRIVATE",
                           active_profile=current, active_profile_applied=applied,
                           credentials_present=True)]))
elif verb in ("use", "add"):
    assert args[0] == "antigravity"
    if verb == "add":
        assert args[2:] == ["--from-live", "--credential-backend", "system-keyring", "--label", "Third"]
        result = dict(profile=args[1], tool="agy", active=True, credential_backend="system_keyring")
    else:
        assert len(args) == 2
        result = dict(active={"agy": args[1]}, live_match={"agy": applied})
    state.write_text(args[1])
    with (root / "writes").open("a") as f:
        f.write(verb + "\n")
    if (root / "lost").exists():
        sys.exit("PRIVATE")
    print(json.dumps(dict(ok=True, command=verb, result=result)))
else:
    raise AssertionError(verb)
