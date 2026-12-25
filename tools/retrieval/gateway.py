"""Optional Android test bridge. Only URL annotations cross the device boundary."""
import base64
import json
import os
import secrets
import subprocess

APP = "dev.parallax.app.debug"
TEST = "dev.parallax.app.RetrievalDeviceTest"
RUNNER = APP + ".test/androidx.test.runner.AndroidJUnitRunner"


def adb(*args, timeout=20):
    env = os.environ.copy()
    env.pop("MONID_API_KEY", None)
    result = subprocess.run(["adb", *args], capture_output=True, env=env, timeout=timeout,
                            text=True, check=True)
    return result.stdout


def capture(root, topic):
    nonce = secrets.token_hex(8)
    folder = "cache/retrieval-" + nonce
    payload = base64.urlsafe_b64encode(json.dumps(topic).encode()).decode()
    try:
        result = adb("shell", "am", "instrument", "-w", "-e", "class", TEST,
                     "-e", "parallaxRetrieval", "paired", "-e", "nonce", nonce,
                     "-e", "topic", payload, RUNNER, timeout=420)
        for page in (0, 1):
            data = adb("exec-out", "run-as", APP, "cat", f"{folder}/{page}.json")
            if not data.strip().startswith("{"):
                raise RuntimeError("Gateway capture incomplete. Check debug sign-in and device connectivity.")
            record = json.loads(data)
            if record.get("topic") != topic or record.get("status") != "ok":
                raise ValueError("Unexpected device output")
            (root / f"{topic['id']}-chatgpt-{page}.json").write_text(data)
        if "FAILURES!!!" in result:
            raise RuntimeError("Gateway capture failed")
    finally:
        adb("shell", "run-as", APP, "rm", "-f", f"{folder}/0.json", f"{folder}/1.json")
        adb("shell", "run-as", APP, "rmdir", folder)
