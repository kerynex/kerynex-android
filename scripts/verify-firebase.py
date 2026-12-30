"""Check Android client configuration after resource shrinking without logging values."""
import os
from pathlib import Path
import re
import subprocess
import sys


def verify(apk):
    aapt = Path(os.environ["ANDROID_HOME"]) / "build-tools/36.0.0/aapt2"
    resources = subprocess.check_output([aapt, "dump", "resources", apk], text=True)
    expected = {
        "google_app_id": "APPLICATION_ID",
        "google_api_key": "API_KEY",
        "gcm_defaultSenderId": "SENDER_ID",
        "project_id": "PROJECT_ID",
    }
    for name, suffix in expected.items():
        value = os.environ.get("KERYNEX_FIREBASE_" + suffix)
        values = re.findall(rf' string/{name}\s*\n\s*\(\) "([^"]+)"', resources)
        if not value or values != [value]:
            raise ValueError(f"{apk.name}: missing or unexpected Firebase resource {name}")
    manifest = subprocess.check_output(
        [aapt, "dump", "xmltree", apk, "--file", "AndroidManifest.xml"], text=True
    )
    for component in (
        "com.google.firebase.provider.FirebaseInitProvider",
        "io.github.kerynex.android.service.KerynexFirebaseService",
        "com.google.firebase.MESSAGING_EVENT",
    ):
        if component not in manifest:
            raise ValueError(f"{apk.name}: missing {component}")
    print(f"{apk.name}: verified Firebase client resources and messaging components")


if __name__ == "__main__":
    if not sys.argv[1:]:
        raise SystemExit("Pass at least one APK")
    for path in sys.argv[1:]:
        verify(Path(path))
