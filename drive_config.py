"""Per-user backup destination shared by the script and Windows app."""
import json, os, tempfile
from pathlib import Path

def home():
    return Path.home()/".localbackups"

def saved_folder():
    try:
        value=json.loads((home()/"settings.json").read_text(encoding="utf-8"))["folder"]
        if isinstance(value,str) and Path(value).is_absolute():
            return Path(value)
    except (KeyError,ValueError,OSError,TypeError):
        pass
    return None

def remember(folder):
    folder=Path(folder).resolve(strict=True)
    if not folder.is_dir():
        raise NotADirectoryError(str(folder))
    home().mkdir(exist_ok=True)
    with tempfile.NamedTemporaryFile(mode="w",encoding="utf-8",dir=home(),delete=False) as f:
        json.dump({"folder":str(folder)},f)
    os.replace(f.name,home()/"settings.json")
    return folder
