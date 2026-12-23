"""Opt-in ADB deployment to one authorized Android phone. No server or polling."""
import hashlib
import ipaddress
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import time

ROOT = Path(__file__).resolve().parents[1]
LOCAL = Path.home() / "AppData/Local"
STATE = LOCAL / "QuickNotes/phone.json"
SDK = Path(os.getenv("ANDROID_HOME") or LOCAL / "Android/Sdk")
ADB = SDK / "platform-tools/adb.exe"
PACKAGE = "org.quicknotes.pocket"
APK = ROOT / "app/build/outputs/apk/personal/app-personal.apk"


def adb(*args, timeout=25):
    result = subprocess.run([str(ADB), *args], capture_output=True, text=True,
                            errors="replace", timeout=timeout)
    if result.returncode:
        raise RuntimeError(result.stderr.strip() or result.stdout.strip() or "ADB failed.")
    return result.stdout.strip()


def connections():
    # Require a single physical device. Transport IDs prevent switching targets mid-update.
    devices = []
    for line in adb("devices", "-l").splitlines()[1:]:
        fields = line.split()
        if len(fields) < 2 or fields[1] != "device" or fields[0].startswith("emulator-"):
            continue
        for field in fields[2:]:
            if re.fullmatch(r"transport_id:\d+", field):
                devices.append(("-t", field.split(":")[1]))
    if len(devices) > 1:
        raise RuntimeError("Connect just one phone. If using Wi-Fi, unplug the USB cable.")
    return devices


def fingerprint(target):
    value = adb(*target, "shell", "settings", "get", "secure", "android_id")
    if not re.fullmatch(r"[0-9a-fA-F]{1,16}", value):
        raise RuntimeError("Could not identify this Android user. No changes made.")
    return hashlib.sha256(value.encode()).hexdigest()


def save(config):
    STATE.parent.mkdir(parents=True, exist_ok=True)
    temp = STATE.with_suffix(".tmp")
    temp.write_text(json.dumps(config), encoding="utf-8")
    temp.replace(STATE)


def load():
    if not STATE.exists():
        raise RuntimeError("Automatic updates are off. Set up this phone first.")
    config = json.loads(STATE.read_text(encoding="utf-8"))
    if Path(config["project"]) != ROOT:
        raise RuntimeError("Enrollment belongs to another project folder. Set up this folder first.")
    return config


def digest(path):
    with path.open("rb") as f:
        h = hashlib.sha256()
        for block in iter(lambda: f.read(1024 * 1024), b""):
            h.update(block)
    return h.hexdigest()


def stage(config):
    # Only the checked personal build can become the next update.
    meta = json.loads((APK.parent / "output-metadata.json").read_text(encoding="utf-8"))
    item, = meta["elements"]
    if (meta["applicationId"] != PACKAGE or meta["variantName"] != "personal"
            or item["outputFile"] != APK.name or not isinstance(item["versionCode"], int)):
        raise RuntimeError("Unexpected APK metadata. Stopping.")
    if item["versionCode"] < config.get("version", 0):
        raise RuntimeError("Refusing to replace a newer build.")
    name = item["versionName"]
    if not re.fullmatch(r"[0-9][0-9a-zA-Z._-]*", name):
        raise RuntimeError("Unexpected version name.")
    path = ROOT / "dist" / f"Quick-Notes-{name}.apk"
    path.parent.mkdir(exist_ok=True)
    checksum = digest(APK)
    if not path.exists() or digest(path) != checksum:
        temp = path.with_suffix(".apk.part")
        shutil.copyfile(APK, temp)
        temp.replace(path)
    config.update(apk=path.name, version=item["versionCode"], sha256=checksum)
    save(config)
    print(f"Ready: {path.name}")


def install(config):
    if not config.get("apk"):
        print("No pending build. The next successful personal build will update this phone.")
        return
    devices = connections()
    if not devices:
        print("Phone offline or unauthorized. Reconnect and choose Update now in Phone updates.cmd.")
        return
    target, = devices
    if fingerprint(target) != config["phone"]:
        raise RuntimeError("A different phone or Android user is connected. Update skipped.")
    apk = ROOT / "dist" / config["apk"]
    if apk.resolve().parent != (ROOT / "dist").resolve() or digest(apk) != config["sha256"]:
        raise RuntimeError("The saved APK changed. Run a fresh personal build.")
    app_path = adb(*target, "shell", "pm", "path", PACKAGE)
    if not app_path.startswith("package:"):
        raise RuntimeError("Quick Notes is not installed. This tool only updates existing installations.")
    if config.get("installed") == config["sha256"]:
        print("This build was already installed by the updater.")
        return
    # Android enforces signing continuity and blocks downgrades. Never uninstall or clear data.
    result = adb(*target, "install", "-r", str(apk), timeout=300)
    if "Success" not in result.splitlines():
        raise RuntimeError(result or "Android did not confirm installation.")
    config["installed"] = config["sha256"]
    save(config)
    print(f"Updated Quick Notes using {apk.name}. Your app data was kept.")


def endpoint(label):
    address, _, port = input(label).strip().rpartition(":")
    ipaddress.IPv4Address(address)
    if not port.isdecimal() or not 1 <= int(port) <= 65535:
        raise ValueError("Enter the IP and port shown on your phone, e.g. 192.168.1.5:40123.")
    return f"{address}:{port}"


def connect():
    print("Use the IP address & port on the main Wireless debugging screen.")
    print(adb("connect", endpoint("Connection IP:port > ")))


def enroll(wireless):
    if wireless:
        print("Use the same trusted Wi-Fi network. On the phone open Developer options,")
        print("Wireless debugging, then Pair device with pairing code.")
        address = endpoint("Pairing IP:port > ")
        # ADB prompts locally. Never store the pairing code or put it on the command line.
        subprocess.run([str(ADB), "pair", address], check=True)
        for _ in range(6):
            if connections():
                break
            time.sleep(1)
        else:
            connect()
    devices = connections()
    if not devices:
        raise RuntimeError("No authorized phone. Unlock the phone and approve this PC, then retry.")
    target, = devices
    model = adb(*target, "shell", "getprop", "ro.product.model")
    identity = fingerprint(target)
    print(f"Phone: {model}")
    print("ADB gives this PC debugging access beyond Quick Notes. Use only a trusted PC.")
    print("Future checked personal builds from this folder will update Quick Notes on this phone.")
    if input("Enable automatic updates for this phone? [y/N] ").strip().lower() != "y":
        return
    save({"project": str(ROOT), "phone": identity})
    print("Enabled. Keep the phone connected during future builds. No need to reinstall now.")


def main():
    if sys.argv[1:] == ["--after-build"]:
        config = load()
        stage(config)
        install(config)
        return
    print("Quick Notes | Phone updates")
    print("1  Pair over Wi-Fi and enable updates")
    print("2  Enable updates for an already connected phone (USB or Wi-Fi)")
    print("3  Update now from the latest checked build")
    print("4  Reconnect a paired phone over Wi-Fi and update now")
    print("5  Disable automatic updates on this PC")
    print("Enter  Exit")
    choice = input("> ").strip()
    if choice in ("1", "2"):
        enroll(choice == "1")
    elif choice in ("3", "4"):
        config = load()
        if choice == "4":
            connect()
        install(config)
    elif choice == "5":
        load()
        STATE.unlink()
        print("Off. To revoke debugging access, also forget this PC in Android's Developer options.")


if __name__ == "__main__":
    try:
        main()
    except (OSError, RuntimeError, subprocess.SubprocessError, ValueError, KeyError) as error:
        print(f"Phone update stopped: {error}")
        sys.exit(1)
