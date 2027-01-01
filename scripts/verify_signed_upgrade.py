"""Exact signed internal APK install-over smoke; synthetic disposable CI emulator only."""
import hashlib, os, pathlib, re, shlex, subprocess, time, xml.etree.ElementTree as ET

PKG = "com.edenpractical.anchor"
CERT = "f06aafa0c98eabab51627562b0aad9f82fe412a96c7a7beef66200b9905aa4a9"
PAIRS = [
    ("old/Eden-Anchor-100214.apk", 100214, "f4c80e5706232b0a124d77c34522a90021e1ced9b65206548ba30ecefb49a023"),
    ("new/Eden-Anchor-100238.apk", 100238, "b493ee3af228846ccbd20e31e99126c4b9c286f9b3ba6f6459ad138acd462d60"),
]
def require(condition, msg):
    if not condition:
        raise RuntimeError(msg)

def run(*args, timeout=60):
    return subprocess.run(args, check=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                          text=True, timeout=timeout).stdout.strip()

def preflight():
    verify_alarm_parser()
    bt = pathlib.Path(os.environ["ANDROID_HOME"]) / "build-tools/35.0.0"
    for path, version, digest in PAIRS:
        require(hashlib.sha256(pathlib.Path(path).read_bytes()).hexdigest() == digest, "APK digest mismatch")
        sign = run(str(bt/"apksigner"), "verify", "--verbose", "--print-certs", path)
        require(re.findall(r"Signer #\d+ certificate SHA-256 digest: ([0-9a-f]+)", sign) == [CERT], "Signer mismatch")
        badge = run(str(bt/"aapt"), "dump", "badging", path)
        require(f"package: name='{PKG}' versionCode='{version}'" in badge, "Package/version mismatch")
        print("PASS exact signed APK", version, flush=True)

def adb(*args, timeout=60):
    return run("adb", "-s", os.environ["ANDROID_SERIAL"], *args, timeout=timeout)

def shell(*args):
    return adb("shell", shlex.join(args))

def dump():
    for _ in range(4):
        try:
            shell("rm", "-f", "/data/local/tmp/anchor-upgrade.xml")
            shell("uiautomator", "dump", "/data/local/tmp/anchor-upgrade.xml")
            root = ET.fromstring(shell("cat", "/data/local/tmp/anchor-upgrade.xml"))
            return list(root.iter("node"))
        except (subprocess.CalledProcessError, ET.ParseError):
            time.sleep(1)
    raise RuntimeError("UI hierarchy unavailable")

def bounds(node):
    return tuple(map(int, re.findall(r"\d+", node.attrib["bounds"])))

def tap_node(node):
    x1,y1,x2,y2 = bounds(node)
    require(x2>x1 and y2>y1, "UI target offscreen")
    shell("input","tap",str((x1+x2)//2),str((y1+y2)//2))
    time.sleep(.5)

def seek(label, click=False, scroll=False):
    for i in range(7 if scroll else 4):
        for node in dump():
            a=node.attrib
            if label.casefold() not in (a.get("text","").casefold(), a.get("content-desc","").casefold()):
                continue
            x1,y1,x2,y2=bounds(node)
            if x2>x1 and y2>y1:
                if click: tap_node(node)
                return
        if scroll:
            dims = re.findall(r"(\d+)x(\d+)", shell("wm","size"))
            w,h = map(int,dims[-1])
            shell("input","swipe",str(w//2),str(h*3//4),str(w//2),str(h//3),"400")
        else: time.sleep(.5)
    print("Synthetic visible labels:", [(n.attrib.get("text"),n.attrib.get("content-desc")) for n in dump() if n.attrib.get("text")],flush=True)
    raise RuntimeError("Synthetic UI target not found: "+label)

def type_exact(value):
    # Input injection can duplicate an initial key on a loaded emulator.
    # Verify the actual focused synthetic editor before committing the record.
    for attempt in range(3):
        if attempt:
            shell("input","keyevent","123")
            shell("input","keyevent",*(["67"]*80))
        shell("input","text",value)
        time.sleep(.5)
        fields=[n for n in dump() if n.attrib.get("class")=="android.widget.EditText"
                and n.attrib.get("focused")=="true"]
        require(len(fields)==1,"Synthetic editor lost input focus")
        if fields[0].attrib.get("text")==value:
            return
        print("Synthetic input mismatch; retrying before save",flush=True)
    raise RuntimeError("Synthetic input did not match requested value")

def fill(index, value):
    fields = [n for n in dump() if n.attrib.get("class") == "android.widget.EditText" and bounds(n)[3]>bounds(n)[1]]
    require(len(fields)>index, "Expected editable field unavailable")
    tap_node(fields[index])
    type_exact(value)

def fill_named(hint, value):
    # Use the actual field hint rather than its changing visible index.
    # A dialog's scroll viewport can clip a multiline field after title entry.
    for _ in range(7):
        nodes = dump()
        for n in nodes:
            a = n.attrib
            if a.get("class") == "android.widget.EditText" and hint in (a.get("text"),a.get("hint"),a.get("content-desc")):
                x1,y1,x2,y2 = bounds(n)
                if x2>x1 and y2>y1:
                    tap_node(n)
                    type_exact(value)
                    return
        scrollers = [n for n in nodes if n.attrib.get("scrollable")=="true" and bounds(n)[3]-bounds(n)[1]>100]
        if scrollers:
            x1,y1,x2,y2 = bounds(scrollers[-1])
            shell("input","swipe",str((x1+x2)//2),str(y1+(y2-y1)*4//5),
                  str((x1+x2)//2),str(y1+(y2-y1)//5),"450")
        time.sleep(.5)
    # Only synthetic CI UI is inspected. Print concise diagnostics, not screenshots.
    print("Synthetic dialog nodes:", [(n.attrib.get("class"),n.attrib.get("text"),
           n.attrib.get("content-desc"),n.attrib.get("bounds")) for n in dump()
           if n.attrib.get("text") or n.attrib.get("class")=="android.widget.EditText"],flush=True)
    raise RuntimeError("Expected editable field unavailable: "+hint)

def hide_keyboard():
    state=shell("dumpsys","input_method")
    if re.search(r"(?:mInputShown|mIsInputViewShown)=true",state):
        shell("input","keyevent","4")
        time.sleep(.5)

def start(tab):
    shell("am","force-stop",PKG)
    out=shell("am","start","-W","-n",PKG+"/com.edenpractical.anchor.MainActivity","--es","anchor_tab",tab)
    require("Status: ok" in out, "Activity start failed")
    time.sleep(1)

def installed(version):
    p=shell("dumpsys","package",PKG)
    require(re.search(r"\bversionCode="+str(version)+r"\b",p), "Wrong installed version")
    match=re.search(r"firstInstallTime=([^\n]+)",p)
    require(match is not None,"Missing install continuity metadata")
    return match[1].strip()

def checkin(marker):
    start("Check-in")
    seek("Okay",True,True)
    seek("Add a note (optional)",True,True)
    fill(0,marker)
    hide_keyboard()
    seek("Save check-in",True,True)
    start("History")
    seek(marker,scroll=True)

def check_records():
    start("History")
    seek("AnchorUpgradeMood214",scroll=True)
    start("Today")
    seek("AnchorUpgradeRoutine214",scroll=True)
    start("My notebooks")
    seek("All pages",True,True)
    seek("AnchorUpgradePage214",scroll=True)
    seek("AnchorUpgradeBody214",scroll=True)

def open_preferences():
    start("Today")
    seek("Settings",True)
    seek("Personal preferences",True,True)

def seed_preference():
    open_preferences()
    seek("Add a name",True,True)
    fill_named("Name or nickname","AnchorUpgradeName214")
    hide_keyboard()
    seek("Save",True,True)
    check_preference()

def check_preference():
    open_preferences()
    seek("AnchorUpgradeName214",scroll=True)

def has_pending_routine_alarm(output):
    """Match exact reminder tags only inside a pending scheduler section."""
    lines=output.splitlines()
    for i,line in enumerate(lines):
        if not re.fullmatch(r"(?:\d+\s+)?Pending (?:alarms|alarm batches|alarm store):(?:\s*\d+)?",line.strip(),re.IGNORECASE):
            continue
        indent=len(line)-len(line.lstrip())
        for entry in lines[i+1:]:
            if entry.strip() and len(entry)-len(entry.lstrip())<=indent:
                break
            if re.fullmatch(r"\s*tag=\*(?:w)?alarm\*:com\.edenpractical\.anchor\.REMINDER\s*",entry):
                return True
    return False

def verify_alarm_parser():
    # Android 35 observed format, and older unnumbered section format.
    tag="      tag=*walarm*:com.edenpractical.anchor.REMINDER"
    for heading in ("46 pending alarms:", "Pending alarms:", "Pending alarm store:"):
        require(has_pending_routine_alarm("  "+heading+"\n    RTC_WAKEUP #20: Alarm{}\n"+tag),
                "Pending alarm fixture rejected")
    require(not has_pending_routine_alarm("  Alarm history:\n"+tag), "Historical alarm matched")
    require(not has_pending_routine_alarm("  46 pending alarms:\n    unrelated\n  Alarm history:\n"+tag),
            "Alarm outside pending section matched")
    require(not has_pending_routine_alarm("  46 pending alarms:\n"+tag+"_OTHER"),
            "Wrong reminder action matched")
    print("PASS pending alarm parser fixtures",flush=True)

def pending_routine_alarm():
    return has_pending_routine_alarm(shell("dumpsys","alarm"))

def wait_for_routine_alarm():
    for _ in range(15):
        if pending_routine_alarm():
            return
        time.sleep(2)
    # Diagnostics only on the disposable synthetic emulator. Do not treat historical
    # records as a pending alarm, and do not add false-positive fallback matching.
    lines=shell("dumpsys","alarm").splitlines()
    interesting=set()
    for i,line in enumerate(lines):
        if re.search(r"pending|alarm store|com\.edenpractical\.anchor",line,re.IGNORECASE):
            interesting.update(range(max(0,i-2),min(len(lines),i+4)))
    print("Synthetic scheduler diagnostic:", "\n".join(lines[i] for i in sorted(interesting))[:18000],flush=True)
    raise RuntimeError("Routine alarm not observed in pending scheduler entries")

def reboot_and_check(first):
    # Leave the app launched, not force-stopped. Android must rebuild on reboot.
    start("Today")
    wait_for_routine_alarm()
    print("PASS pending routine alarm before reboot",flush=True)
    adb("reboot",timeout=60)
    adb("wait-for-device",timeout=150)
    for _ in range(90):
        try:
            if shell("getprop","sys.boot_completed")=="1":
                break
        except subprocess.CalledProcessError:
            pass
        time.sleep(2)
    else:
        raise RuntimeError("Emulator reboot did not complete")
    shell("input","keyevent","82")
    # Check before opening Anchor: distinguish receiver rebuild from activity launch.
    wait_for_routine_alarm()
    print("PASS pending routine alarm rebuilt after reboot without opening Anchor",flush=True)
    require(installed(100238)==first,"Install identity changed across reboot")
    check_records()
    check_preference()
    print("PASS records and personal preference after reboot",flush=True)

def main():
    preflight()
    require(os.environ.get("GITHUB_ACTIONS")=="true", "CI only")
    require(re.fullmatch(r"emulator-\d+",os.environ.get("ANDROID_SERIAL","")), "Explicit emulator required")
    require(shell("getprop","ro.kernel.qemu")=="1", "Real device refused")
    require(not shell("pm","list","packages",PKG), "Emulator is not fresh; refusal to clear or uninstall")
    require("Success" in adb("install",PAIRS[0][0],timeout=180), "Old APK install failed")
    first=installed(100214)
    checkin("AnchorUpgradeMood214")
    print("PASS old check-in saved and cold reopened",flush=True)
    start("Add task")
    seek("Add routine",True,True)
    fill(0,"AnchorUpgradeRoutine214")
    hide_keyboard()
    seek("Save",True,True)
    start("Today")
    seek("AnchorUpgradeRoutine214",scroll=True)
    print("PASS old routine saved and cold reopened",flush=True)
    start("My notebooks")
    seek("Write a page",True,True)
    fill_named("Title (optional)","AnchorUpgradePage214")
    # Journal onKeyListener intercepts BACK to offer draft retention. Keep
    # the same resized full-screen editor open until saving both fields.
    fill_named("Write what\u0027s on your mind…","AnchorUpgradeBody214")
    seek("Save page",True,True)
    check_records()
    seed_preference()
    print("PASS old APK cold-open synthetic check-in, routine, notebook and personal name",flush=True)
    shell("am","force-stop",PKG)
    require("Success" in adb("install","-r",PAIRS[1][0],timeout=180),"Install-over failed")
    require(installed(100238)==first,"First install identity changed")
    check_records()
    check_preference()
    print("PASS same first install, all three synthetic records and personal name after upgrade",flush=True)
    checkin("AnchorUpgradeMood238")
    check_records()
    print("PASS new write and cold reopen without losing previous records",flush=True)
    reboot_and_check(first)

if __name__=="__main__":
    main()
