"""Prepare the two verified mobile UI plugins for the DroidDeck web profile."""
import hashlib
import io
import json
import sys
import tarfile
from pathlib import Path

directory = Path(sys.argv[1])
packages = {
    "dsh-android-dsh-client-ui-responsive-0.3.3.tgz": "7f00092a8cb3e82bbe9e7ae3c860534e70ed0c16ab7062f566aa4eb4c326bfee",
    "dsh-android-dsh-host-web-compat-0.1.16.tgz": "b9ecb4034ddb68353b544e6f06aead4270091258f5a331e6d72d2b0be0c32025",
}
output = directory / "deck-web-plugins.tar.gz"
with tarfile.open(output, "w:gz") as bundle:
    for archive, digest in packages.items():
        source = directory / archive
        assert hashlib.sha256(source.read_bytes()).hexdigest() == digest, archive
        package = archive.split("dsh-android-")[1].rsplit("-", 1)[0]
        with tarfile.open(source) as tar:
            for member in tar:
                if not member.isfile():
                    continue
                path = Path(member.name).relative_to("package")
                assert ".." not in path.parts
                data = tar.extractfile(member).read()
                if package == "dsh-client-ui-responsive" and str(path) == "package.json":
                    metadata = json.loads(data)
                    metadata["version"] = "0.3.3-deck.rc5.1"
                    for key in ("peerDependencies", "devDependencies", "overrides"):
                        for dependency, version in metadata.get(key, {}).items():
                            if dependency.startswith("@deepseek-ai/dsh-") and version == "0.2.2-rc.3":
                                metadata[key][dependency] = "0.2.2-rc.5"
                    data = (json.dumps(metadata, indent=2) + "\n").encode()
                if package == "dsh-host-web-compat" and str(path) == "lib/index.js":
                    # The stock native picker replaces the guest's working directoryPicker service.
                    # This WebView has no native picker bridge. Only install browser compatibility.
                    anchor = b"export function apply(ctx) {"
                    assert data.count(anchor) == 1
                    data = data.replace(anchor, b"""export function apply(ctx, config = {}) {
  if (config.droidDeckWebView === true) {
    ctx.webServer.tapIndex(html => {
      if (html.includes('id="dsh-deck-web-compat"')) return html;
      const browser = '<script id="dsh-deck-web-compat">' + POLYFILL_SCRIPT_BODY + '</script>'
        + CLIPBOARD_FALLBACK_SCRIPT;
      return html.replace('</head>', () => browser + '</head>');
    });
    return;
  }""")
                info = tarfile.TarInfo(str(Path(package) / path))
                info.size = len(data)
                info.mode = 0o644
                bundle.addfile(info, io.BytesIO(data))
print(output)
