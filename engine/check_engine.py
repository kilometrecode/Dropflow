"""Check that the staged engine still has every hook the app relies on.

Run after engine/fetch.sh (or prepare.py). It reads engine/generated/cyberdrop_dl
without importing it and fails with a list of what moved or disappeared:

- the functions and methods that app/src/main/python patches or calls,
- that nothing imports those names directly, which would bypass the patches,
- every command-line flag the app passes, in upstream's generated CLI reference.
"""
from pathlib import Path
import ast
import re
import sys

here = Path(__file__).resolve().parent
root = here.parent
package = here / "generated" / "cyberdrop_dl"

# module: names that must exist there; "Class.method" for methods.
REQUIRED = {
    "__main__": ["run_cdl"],
    "network.downloads": ["DownloadClient._make_hook", "DownloadClient.download_file"],
    "aio": ["run"],
    "stats": ["print_errors"],
    "database.history": ["HistoryTable.insert_incompleted"],
    "ffprobe": ["_get_bin_version"],
}
# media_tools.py supports either subprocess layout.
LAYOUTS = {
    "aio_subprocess (older engines)": {"aio_subprocess": ["which", "call", "Result"]},
    "system + aio (newer engines)": {"system": ["which", "SubprocessResult", "SubprocessCMD"], "aio": ["subprocess_call"]},
}
# Patched module attributes that must always be looked up through the module.
PATCHED = {"aio": {"run", "subprocess_call"}, "stats": {"print_errors"}, "system": {"which"},
           "aio_subprocess": {"which", "call"}, "ffprobe": {"_get_bin_version"}}


def module_file(name):
    base = package.joinpath(*name.split("."))
    for path in (base.with_suffix(".py"), base / "__init__.py"):
        if path.is_file():
            return path
    return None


def definitions(path):
    tree = ast.parse(path.read_text(), str(path))
    names = set()
    for node in tree.body:
        if isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef, ast.ClassDef)):
            names.add(node.name)
        if isinstance(node, ast.ClassDef):
            names.update(f"{node.name}.{item.name}" for item in node.body
                         if isinstance(item, (ast.FunctionDef, ast.AsyncFunctionDef)))
        if isinstance(node, (ast.Assign, ast.AnnAssign)):
            targets = node.targets if isinstance(node, ast.Assign) else [node.target]
            names.update(t.id for t in targets if isinstance(t, ast.Name))
    return names


def missing(spec):
    problems = []
    for module, names in spec.items():
        path = module_file(module)
        if path is None:
            problems.append(f"cyberdrop_dl.{module} is missing")
            continue
        found = definitions(path)
        problems += [f"cyberdrop_dl.{module}.{n} is missing" for n in names if n not in found]
    return problems


def direct_imports():
    problems = []
    for path in package.rglob("*.py"):
        parts = path.relative_to(package).with_suffix("").parts
        here_pkg = parts[:-1] if parts[-1] != "__init__" else parts[:-1]
        for node in ast.walk(ast.parse(path.read_text(), str(path))):
            if not isinstance(node, ast.ImportFrom):
                continue
            if node.level:
                base = list(here_pkg[: len(here_pkg) - node.level + 1]) if node.level > 1 else list(here_pkg)
                module = ".".join(base + ([node.module] if node.module else []))
            elif node.module and node.module.startswith("cyberdrop_dl."):
                module = node.module[len("cyberdrop_dl."):]
            else:
                continue
            for alias in node.names:
                if alias.name in PATCHED.get(module, ()):
                    problems.append(f"{path.relative_to(package.parent)} imports {alias.name} from {module} directly, so the app's patch would miss it")
    return problems


def flags():
    reference = package / "commands" / "commands.md"
    if not reference.is_file():
        return ["cyberdrop_dl/commands/commands.md is missing, so the app's CLI flags can't be checked"]
    text = reference.read_text()
    used = set()
    for source in (root / "app" / "src").rglob("*"):
        if source.suffix in (".kt", ".py"):
            used.update(re.findall(r'"(--[a-z][a-z0-9.-]*)"', source.read_text()))
    return [f"the CLI no longer documents {flag}, which the app passes" for flag in sorted(used)
            if not re.search(rf"`{re.escape(flag)}[ ,`]|, {re.escape(flag)}[ ,`]", text)]


def main():
    if not package.is_dir():
        sys.exit("Run ./engine/fetch.sh first")
    problems = missing(REQUIRED)
    layouts = [name for name, spec in LAYOUTS.items() if not missing(spec)]
    if not layouts:
        problems.append("neither subprocess layout that media_tools.py supports is present")
    problems += direct_imports() + flags()
    if problems:
        sys.exit("The new engine changed something the app hooks into. Update app/src/main/python first:\n- "
                 + "\n- ".join(problems))
    print(f"Engine hooks OK (subprocess layout: {layouts[0]})")


if __name__ == "__main__":
    main()
