"""
Campfire sandbox runner (executed by Chaquopy, real CPython).

Lives at: app/src/main/python/campfire_runner.py

Runs one user script inside the workspace with:
  * cwd/HOME/TMPDIR pointed into the sandbox
  * captured + size-capped stdout/stderr
  * a wall-clock timeout (async exception injected into the script thread)
  * an audit hook that blocks file access outside the sandbox, subprocesses and network

The audit hook is a guard rail against a small LLM writing sloppy code, not a hardened
security boundary against a determined attacker.
"""
import builtins
import ctypes
import io
import json
import os
import sys
import threading
import traceback

MAX_CHARS = 64 * 1024


class _Timeout(BaseException):
    pass


class _CappedIO(io.TextIOBase):
    def __init__(self, cap):
        self._buf = []
        self._size = 0
        self._cap = cap
        self._truncated = False

    def writable(self):
        return True

    def write(self, s):
        if not isinstance(s, str):
            s = str(s)
        room = self._cap - self._size
        if room <= 0:
            self._truncated = True
            return len(s)
        if len(s) > room:
            s = s[:room]
            self._truncated = True
        self._buf.append(s)
        self._size += len(s)
        return len(s)

    def flush(self):
        pass

    def getvalue(self):
        text = "".join(self._buf)
        if self._truncated:
            text += "\n...[Output truncated at %d KB]" % (self._cap // 1024)
        return text


# ---------------------------------------------------------------------------
# Audit hook (installed once per process, only enforces while a script is running)
# ---------------------------------------------------------------------------
_active = False
_write_roots = []   # may read + write
_deny_read = []     # may not read (app private data, shared storage)
_allow_read = []    # exceptions inside _deny_read (Chaquopy's extracted stdlib etc.)

_BLOCKED_EVENTS = {
    "os.system": "Running shell commands",
    "os.exec": "Running other programs",
    "os.posix_spawn": "Running other programs",
    "os.spawn": "Running other programs",
    "os.fork": "Forking processes",
    "os.forkpty": "Forking processes",
    "subprocess.Popen": "Running subprocesses",
    "ctypes.dlopen": "Loading native libraries",
    "socket.connect": "Network access",
    "socket.bind": "Network access",
    "socket.getaddrinfo": "Network access",
    "socket.gethostbyname": "Network access",
}
_WRITE_PATH_EVENTS = {"os.remove", "os.rmdir", "os.mkdir", "os.chmod", "os.truncate",
                      "os.symlink", "os.link", "os.rename"}
_READ_PATH_EVENTS = {"os.listdir", "os.scandir", "os.chdir"}


def _under(path, root):
    return path == root or path.startswith(root + os.sep)


def _real(path):
    try:
        return os.path.realpath(os.fsdecode(path))
    except Exception:
        return None


def _check(path, writing):
    if not isinstance(path, (str, bytes, os.PathLike)):
        return  # file descriptors etc.
    p = _real(path)
    if p is None:
        return
    if any(_under(p, r) for r in _write_roots):
        return
    if writing:
        raise PermissionError("Sandbox violation: writing outside the workspace is blocked: %s" % p)
    if any(_under(p, r) for r in _allow_read):
        return
    if any(_under(p, r) for r in _deny_read):
        raise PermissionError("Sandbox violation: reading outside the workspace is blocked: %s" % p)


def _hook(event, args):
    if not _active:
        return
    if event in _BLOCKED_EVENTS:
        raise PermissionError(
            "Sandbox violation: %s is blocked. Use the approved tools instead." % _BLOCKED_EVENTS[event])
    if event == "open":
        path, mode, flags = args
        if isinstance(flags, int):
            writing = bool(flags & (os.O_WRONLY | os.O_RDWR | os.O_APPEND | os.O_CREAT | os.O_TRUNC))
        else:
            writing = any(c in (mode or "") for c in "wax+")
        _check(path, writing)
    elif event in _WRITE_PATH_EVENTS:
        _check(args[0], True)
        if event == "os.rename":
            _check(args[1], True)
    elif event in _READ_PATH_EVENTS:
        if args and args[0] is not None:
            _check(args[0], False)


if not getattr(sys, "_campfire_hook_installed", False):
    sys.addaudithook(_hook)
    sys._campfire_hook_installed = True


_active_thread = None


def stop_script():
    """Stops the currently executing script thread by injecting a _Timeout exception."""
    global _active_thread
    th = _active_thread
    if th and th.is_alive():
        for _ in range(10):
            ctypes.pythonapi.PyThreadState_SetAsyncExc(
                ctypes.c_ulong(th.ident), ctypes.py_object(_Timeout))
            th.join(0.1)
            if not th.is_alive():
                return True
    return False


# ---------------------------------------------------------------------------
# Entry point called from Kotlin
# ---------------------------------------------------------------------------
def run_script(script_rel, args_json, workspace, home, tmp, deny_read, allow_read, timeout_s):
    """Returns [exit_code:int, stdout:str, stderr:str, timed_out:bool]."""
    global _active, _write_roots, _deny_read, _allow_read, _active_thread

    workspace = os.path.realpath(workspace)
    home = os.path.realpath(home)
    tmp = os.path.realpath(tmp)
    script_full = os.path.realpath(os.path.join(workspace, script_rel))

    out = _CappedIO(MAX_CHARS)
    err = _CappedIO(MAX_CHARS)
    state = {"exit": 0, "timed_out": False}

    def target():
        try:
            with open(script_full, "r", encoding="utf-8") as f:
                source = f.read()
            if not source.strip():
                err.write("Error: Script '%s' is empty (0 bytes).\n" % script_rel)
                state["exit"] = 1
                return
            code = compile(source, script_rel, "exec")
            glb = {"__name__": "__main__", "__file__": script_full,
                   "__builtins__": builtins, "__doc__": None}
            exec(code, glb)
        except _Timeout:
            state["timed_out"] = True
            state["exit"] = 137
            err.write("\n[Script execution stopped by user]\n")
        except SystemExit as e:
            c = e.code
            if c is None:
                state["exit"] = 0
            elif isinstance(c, int):
                state["exit"] = c
            else:
                err.write(str(c) + "\n")
                state["exit"] = 1
        except BaseException as e:  # noqa: BLE001
            state["exit"] = 1
            tb = e.__traceback__.tb_next if e.__traceback__ else None  # hide this wrapper frame
            te = traceback.TracebackException(type(e), e, tb)
            te.stack = traceback.StackSummary.from_list(
                [fr for fr in te.stack if fr.filename != __file__])  # hide sandbox-hook frames
            err.write("".join(te.format()))

    # Save global state we are about to touch
    old = (sys.stdout, sys.stderr, sys.stdin, sys.argv, list(sys.path), os.getcwd(),
           os.environ.get("HOME"), os.environ.get("TMPDIR"))
    modules_before = set(sys.modules)

    try:
        _write_roots = [workspace, home, tmp]
        _deny_read = [p for p in deny_read.split(os.pathsep) if p]
        _allow_read = [p for p in allow_read.split(os.pathsep) if p]

        os.environ["HOME"] = home
        os.environ["TMPDIR"] = tmp
        import tempfile
        tempfile.tempdir = tmp
        os.chdir(workspace)
        sys.path.insert(0, workspace)
        sys.argv = [script_rel] + list(json.loads(args_json))
        sys.stdout, sys.stderr, sys.stdin = out, err, io.StringIO("")

        _active = True
        t = threading.Thread(target=target, name="campfire-script", daemon=True)
        _active_thread = t
        t.start()
        t.join(timeout_s)

        if t.is_alive():
            state["timed_out"] = True
            state["exit"] = -1
            for _ in range(10):  # scripts that swallow the exception get re-poked
                ctypes.pythonapi.PyThreadState_SetAsyncExc(
                    ctypes.c_ulong(t.ident), ctypes.py_object(_Timeout))
                t.join(0.5)
                if not t.is_alive():
                    break
            if t.is_alive():
                err.write("Script is stuck in a native call and could not be stopped.\n")
            elif not err.getvalue():
                err.write("Execution timed out after %ds and was terminated.\n" % timeout_s)
    finally:
        _active_thread = None
        _active = False
        sys.stdout, sys.stderr, sys.stdin, sys.argv = old[0], old[1], old[2], old[3]
        sys.path[:] = old[4]
        try:
            os.chdir(old[5])
        except Exception:
            pass
        for key, val in (("HOME", old[6]), ("TMPDIR", old[7])):
            if val is None:
                os.environ.pop(key, None)
            else:
                os.environ[key] = val
        # Forget modules the script imported from the workspace so edits are picked up next run
        for name in set(sys.modules) - modules_before:
            f = getattr(sys.modules.get(name), "__file__", None)
            if f and _under(os.path.realpath(f), workspace):
                sys.modules.pop(name, None)

    return [state["exit"], out.getvalue(), err.getvalue(), state["timed_out"]]


# ---------------------------------------------------------------------------
# Static check, run right after a script is written (before the user is asked to approve a run)
# ---------------------------------------------------------------------------
def check_script(script_full):
    """Returns a list of 'line N: message' strings ([] = clean). Uses pyflakes if bundled
    (catches undefined names like a mistyped variable), else just syntax-checks."""
    with open(script_full, "r", encoding="utf-8") as f:
        source = f.read()
    try:
        compile(source, script_full, "exec")
    except SyntaxError as e:
        return ["line %s: SyntaxError: %s" % (e.lineno, e.msg)]
    try:
        from pyflakes import checker
        import ast
        tree = ast.parse(source)
        w = checker.Checker(tree, filename=script_full)
        out = []
        for m in sorted(w.messages, key=lambda m: m.lineno):
            out.append("line %d: %s" % (m.lineno, m.message % m.message_args))
        return out
    except ImportError:
        return []

