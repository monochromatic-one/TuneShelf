import base64, json, pathlib
root = pathlib.Path(__file__).resolve().parent.parent
data = json.loads((root / "avatar-assets.json").read_text())
for rel, b64 in data.items():
    p = root / "www" / rel
    p.parent.mkdir(parents=True, exist_ok=True)
    p.write_bytes(base64.b64decode(b64))
print(f"decoded {len(data)} avatar assets")
