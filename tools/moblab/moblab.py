"""Start the shared renderer on demand and send one MCP call."""
import hashlib
import http.client
import json
import os
from pathlib import Path
import shutil
import socket
import subprocess
import sys
import time

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
CONFIG = next((p for p in (ROOT / "moblab.json", HERE / "moblab.json") if p.exists()), None)
PORT = int(os.environ.get("MOBLAB_PORT", "47321"))
HOST = "127.0.0.1"
INIT = {"jsonrpc": "2.0", "id": 1, "method": "initialize", "params": {
    "protocolVersion": "2025-11-25", "capabilities": {}, "clientInfo": {"name": "moblab-cli", "version": "1"}}}


class Draining(ConnectionError):
    pass


def exchange(request):
    connection = http.client.HTTPConnection(HOST, PORT, timeout=185)
    try:
        connection.request("POST", "/mcp", json.dumps(request).encode(),
                           {"Content-Type": "application/json", "Accept": "application/json, text/event-stream"})
        response = connection.getresponse()
        instance = response.getheader("X-Moblab-Instance")
        if response.status == 503 and instance:
            raise Draining()
        if response.status == 202:
            return None, instance
        if response.status != 200:
            raise RuntimeError(f"HTTP {response.status}: {response.read(300)!r}")
        return json.load(response), instance
    finally:
        connection.close()


def status():
    try:
        reply, instance = exchange(INIT)
        if reply["result"]["serverInfo"]["name"] != "moblab":
            raise RuntimeError(f"Another service is using port {PORT}")
        return instance or "legacy"
    except (ConnectionRefusedError, ConnectionResetError, Draining):
        return None


def running():
    return status() is not None


def send(request):
    deadline = time.monotonic() + 200
    while True:
        try:
            return exchange(request)
        except (ConnectionRefusedError, ConnectionResetError, Draining):
            if time.monotonic() >= deadline:
                raise RuntimeError("Moblab did not finish restarting")
            time.sleep(.15)
            start()


def post(request):
    return send(request)[0]


def java():
    installed = sorted((Path(os.environ.get("ProgramFiles", "")) / "Eclipse Adoptium").glob("jdk-25*/bin"))
    if installed:
        binary = installed[-1]
    elif "JAVA_HOME" in os.environ:
        binary = Path(os.environ["JAVA_HOME"]) / "bin"
    elif shutil.which("javac"):
        binary = Path(shutil.which("javac")).parent
    else:
        raise RuntimeError("Install JDK 25 or set JAVA_HOME")
    if CONFIG and "MOBLAB_VANILLA" not in os.environ:
        jar = json.loads(CONFIG.read_text(encoding="utf-8")).get("vanillaJar")
        if jar:
            path = ROOT / jar
            if not path.exists() and (ROOT / ".git").is_file():
                common = subprocess.check_output(["git", "rev-parse", "--path-format=absolute", "--git-common-dir"],
                                                 cwd=ROOT, text=True).strip()
                path = Path(common).parent / jar
            if path.is_file():
                os.environ["MOBLAB_VANILLA"] = str(path)
    sources = sorted(HERE.glob("*.java"))
    key = hashlib.sha256(b"".join(p.read_bytes() for p in sources)).hexdigest()[:16]
    out = ROOT / "run" / "moblab"
    classes = out / ("classes-" + key)
    for folder in (out.parent, out, classes):
        if folder.resolve() != folder:
            raise RuntimeError(f"Unexpected output link at {folder}")
        folder.mkdir(exist_ok=True)
    if not (classes / "ready").exists():
        subprocess.run([binary / "javac", "-J-Xmx128m", "-J-XX:ActiveProcessorCount=2",
                        "-encoding", "UTF-8", "-d", classes, *sources], check=True)
        (classes / "ready").touch()
    return [binary / "java", "-Xms16m", "-Xmx320m", "-XX:ActiveProcessorCount=3", "-XX:+UseSerialGC",
            f"-Dmoblab.port={PORT}", "-cp", classes]


def media_settings():
    # Only the launcher's local settings can select an executable or an asset index.
    settings = ROOT / "moblab.local.json"
    local = json.loads(settings.read_text(encoding="utf-8")) if settings.is_file() else {}
    encoder = os.getenv("MOBLAB_FFMPEG") or shutil.which("ffmpeg") or local.get("ffmpeg")
    if encoder:
        os.environ["MOBLAB_FFMPEG"] = str(Path(encoder).resolve())
    index = os.getenv("MOBLAB_ASSET_INDEX") or local.get("assetIndex")
    if not index:
        home = Path.home()
        game = Path(os.getenv("APPDATA", home)) / ".minecraft"
        stores = [home / ".gradle/caches/neoformruntime/assets", game / "assets",
                  home / "Library/Application Support/minecraft/assets"]
        choices = [p for store in stores for p in (store / "indexes").glob("*.json") if p.stem.isdecimal()]
        index = max(choices, key=lambda p: int(p.stem), default=None)
    if index:
        os.environ["MOBLAB_ASSET_INDEX"] = str(Path(index).resolve())


def launch(previous=None):
    command = java()
    media_settings()
    flags = 0
    if os.name == "nt":
        flags = subprocess.CREATE_NO_WINDOW | subprocess.BELOW_NORMAL_PRIORITY_CLASS | subprocess.CREATE_NEW_PROCESS_GROUP
    with (ROOT / "run" / "moblab" / f"server-{PORT}.log").open("ab") as log:
        handoff = ["--replace", previous] if previous else []
        return subprocess.Popen([*command, "moblab.Moblab", *handoff],
                                cwd=ROOT, stdin=subprocess.DEVNULL, stdout=log, stderr=log,
                                creationflags=flags, start_new_session=os.name != "nt")


def start(replace=False):
    if not replace and running():
        return
    with socket.socket() as lock:
        try:
            lock.bind((HOST, PORT + 1))
        except OSError:
            if replace:
                raise RuntimeError("Another launcher is already starting or replacing Moblab")
            child = previous = None
        else:
            previous = status()
            if previous and not replace:
                return
            if previous == "legacy":
                raise RuntimeError("This server predates live updates. Let it exit or arrange a one-time restart first.")
            child = launch(previous)
        deadline = time.monotonic() + 200
        while time.monotonic() < deadline:
            current = status()
            if current and current != previous:
                return
            if child and child.poll() is not None:
                break
            time.sleep(.15)
    raise RuntimeError(f"Startup failed. See run/moblab/server-{PORT}.log")


def call(tool, **args):
    response = post({"jsonrpc": "2.0", "id": 2, "method": "tools/call", "params": {
        "name": tool, "arguments": {"root": str(ROOT), **args}}})
    if "error" in response:
        raise RuntimeError(response["error"]["message"])
    result = response["result"]
    if result.get("isError"):
        raise RuntimeError(result["content"][0]["text"])
    return result["content"]


def main():
    tool = sys.argv[1] if len(sys.argv) > 1 else "help"
    if tool == "compare":
        subprocess.run([*java(), "moblab.Compare", *sys.argv[2:]], cwd=ROOT, check=True)
        return
    if tool == "serve" and sys.argv[2:] not in ([], ["--replace"]):
        raise ValueError("Use serve or serve --replace")
    start(replace=tool == "serve" and "--replace" in sys.argv)
    if tool == "serve":
        print(f"http://{HOST}:{PORT}/mcp")
    elif tool == "stdio":
        previous = None
        for line in sys.stdin.buffer:
            request = json.loads(line)
            response, instance = send(request)
            if request.get("method") == "initialize" and response and "result" in response:
                response["result"]["capabilities"]["tools"]["listChanged"] = True
            elif previous and previous != instance:
                print(json.dumps({"jsonrpc": "2.0", "method": "notifications/tools/list_changed"}), flush=True)
            previous = instance
            if response is not None:
                print(json.dumps(response, separators=(",", ":")), flush=True)
    elif tool == "help":
        for entry in post({"jsonrpc": "2.0", "id": 2, "method": "tools/list"})["result"]["tools"]:
            print(entry["name"], "-", entry["description"])
            print("  ", " ".join(entry["inputSchema"]["properties"]))
    else:
        args = {}
        for arg in sys.argv[2:]:
            name, value = arg.split("=", 1)
            try:
                args[name] = json.loads(value)
            except ValueError:
                args[name] = value
        for entry in call(tool, **args):
            if entry["type"] == "text":
                print(entry["text"])


if __name__ == "__main__":
    try:
        main()
    except (ValueError, RuntimeError, OSError, subprocess.CalledProcessError) as e:
        sys.exit(str(e))
