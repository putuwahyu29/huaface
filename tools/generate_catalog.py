#!/usr/bin/env python3
"""
Generator catalog.json + previews/ otomatis untuk Store HuaFace Studio di GitHub.

Cara pakai:
  1. Taruh semua file .hwt ke folder ./faces/
  2. Jalankan:
     python3 tools/generate_catalog.py --base-url https://raw.githubusercontent.com/USERNAME/REPO/main --name "Koleksi Watchface Saya"
  3. Push folder faces/, previews/, dan file catalog.json ke GitHub!
"""
import argparse
import hashlib
import json
import re
import sys
import zipfile
from datetime import date
from pathlib import Path
from urllib.parse import quote


def xml_tag(xml: str, tag: str, default: str = "") -> str:
    m = re.search(rf"<{tag}>\s*(.*?)\s*</{tag}>", xml, flags=re.IGNORECASE | re.DOTALL)
    return m.group(1).strip() if m and m.group(1).strip() else default


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def screen_to_models(screen: str) -> list[str]:
    s = screen.upper()
    if "HWHD09" in s or "HNHD01" in s:
        return ["GT 5", "GT 4", "GT 3", "Watch/Ult"]
    if "HWHD02" in s or "HNHD04" in s:
        return ["GT 2"]
    if "HWHD01" in s:
        return ["GT 2 42"]
    if "HWHD13" in s:
        return ["Fit 3/4"]
    if "HWHD11" in s:
        return ["Fit 2"]
    if "HWHD06" in s:
        return ["Fit 1"]
    if "HWHD07" in s or "HNHD02" in s:
        return ["Band 6–11"]
    return ["GT Series"]


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--faces-dir", default="faces")
    parser.add_argument("--previews-dir", default="previews")
    parser.add_argument("--output", default="catalog.json")
    parser.add_argument("--base-url", required=True, help="URL root repo HTTPS, mis. https://raw.githubusercontent.com/USER/REPO/main")
    parser.add_argument("--name", default="HuaFace Watchface Store")
    args = parser.parse_args()

    base_url = args.base_url.rstrip("/")
    if not base_url.lower().startswith("https://"):
        print("Error: --base-url wajib menggunakan https:// (diminta oleh CatalogRepository).", file=sys.stderr)
        sys.exit(2)

    faces_dir = Path(args.faces_dir)
    previews_dir = Path(args.previews_dir)
    previews_dir.mkdir(parents=True, exist_ok=True)

    items = []
    for hwt in sorted(faces_dir.glob("*.hwt")):
        try:
            with zipfile.ZipFile(hwt, "r") as zf:
                names = zf.namelist()
                xml_bytes = zf.read("description.xml")
                xml = xml_bytes.decode("utf-8", errors="ignore")
                title = xml_tag(xml, "title", hwt.stem)
                author = xml_tag(xml, "author", "Komunitas")
                version = xml_tag(xml, "version", "1.0.0")
                screen = xml_tag(xml, "screen", "HWHD09")
                has_aod = any("aod" in n.lower() for n in names)

                preview_url = None
                for candidate in ("preview/cover.jpg", "preview/cover.png", "preview/icon_small.jpg"):
                    if candidate in names:
                        ext = Path(candidate).suffix or ".jpg"
                        prev_name = f"{hwt.stem}{ext}"
                        (previews_dir / prev_name).write_bytes(zf.read(candidate))
                        preview_url = f"{base_url}/{args.previews_dir}/{quote(prev_name)}"
                        break

                item_id = re.sub(r"[^a-z0-9]+", "_", hwt.stem.lower()).strip("_")
                items.append({
                    "id": item_id,
                    "title": title,
                    "author": author,
                    "version": version,
                    "screen": screen,
                    "models": screen_to_models(screen),
                    "category": "Umum",
                    "sizeBytes": hwt.stat().st_size,
                    "previewUrl": preview_url,
                    "downloadUrl": f"{base_url}/{args.faces_dir}/{quote(hwt.name)}",
                    "hasAod": has_aod,
                    "sha256": sha256_file(hwt),
                })
        except Exception as e:
            print(f"[SKIP] {hwt.name}: {e}")

    catalog = {
        "name": args.name,
        "updatedAt": date.today().isoformat(),
        "items": items,
    }
    Path(args.output).write_text(json.dumps(catalog, indent=2, ensure_ascii=False), encoding="utf-8")
    print(f"Selesai! {len(items)} watchface ditulis ke {args.output}")


if __name__ == "__main__":
    main()
