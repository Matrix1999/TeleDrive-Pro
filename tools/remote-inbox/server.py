"""Single-owner, opt-in file inbox. Only locally staged files are downloadable."""
import argparse
import asyncio
import hashlib
import hmac
import json
import os
from pathlib import Path
import shutil
import unicodedata
import uuid

MAX_SIZE = 10 * 1024**3

def valid_segment(value):
    return (0 < len(value) <= 120 and value.strip() and
            not value.startswith(".") and not value.endswith((".", " ")) and
            not any(ord(c) < 32 or ord(c) == 127 or c in '/\\:<>|" ?*'.replace(" ", "") or
                    unicodedata.category(c) == "Cf" for c in value))

def folder_parts(folder):
    parts = folder.split("/") if folder else []
    if len(parts) > 8 or not all(valid_segment(p) for p in parts):
        raise ValueError("Invalid relative folder")
    return parts

def prepare_spool(path):
    path.mkdir(parents=True, exist_ok=True, mode=0o700)
    if path.is_symlink() or path.stat().st_mode & 0o077:
        raise ValueError("Spool must be private (chmod 700) and not a symlink")
    return path

def stage(spool, source, folder):
    folder_parts(folder)
    if not source.is_file() or not valid_segment(source.name):
        raise ValueError("Choose one regular file with a safe name")
    size = source.stat().st_size
    if not 0 < size <= MAX_SIZE:
        raise ValueError("File must be 1 byte to 10 GiB")
    ident = str(uuid.uuid4())
    temp = spool / (ident + ".tmp")
    digest = hashlib.sha256()
    total = 0
    try:
        with source.open("rb") as src, temp.open("xb") as dst:
            while chunk := src.read(1024 * 1024):
                total += len(chunk)
                if total > MAX_SIZE:
                    raise ValueError("File is too large")
                digest.update(chunk)
                dst.write(chunk)
            dst.flush()
            os.fsync(dst.fileno())
        if total != size:
            raise ValueError("Source size changed during staging")
        temp.rename(spool / (ident + ".data"))
        offer = dict(id=ident, name=source.name, size=total, sha256=digest.hexdigest(), folder=folder)
        meta = spool / (ident + ".meta.tmp")
        meta.write_text(json.dumps(offer), encoding="utf-8")
        meta.rename(spool / (ident + ".json"))
        return offer
    except Exception:
        temp.unlink(missing_ok=True)
        (spool / (ident + ".data")).unlink(missing_ok=True)
        (spool / (ident + ".meta.tmp")).unlink(missing_ok=True)
        raise

def load_offer(spool, ident):
    try:
        if str(uuid.UUID(ident)) != ident:
            return None
        manifest = spool / (ident + ".json")
        data = spool / (ident + ".data")
        if manifest.is_symlink() or data.is_symlink() or not data.is_file():
            return None
        offer = json.loads(manifest.read_text(encoding="utf-8"))
        if offer["id"] != ident or offer["size"] != data.stat().st_size:
            return None
        return offer
    except (OSError, ValueError, KeyError):
        return None

def list_offers(spool, after="", limit=100):
    if after and str(uuid.UUID(after)) != after:
        raise ValueError("Invalid cursor")
    if not 1 <= limit <= 100:
        raise ValueError("Invalid limit")
    records = []
    for manifest in sorted(spool.glob("*.json")):
        if manifest.stem <= after:
            continue
        offer = load_offer(spool, manifest.stem)
        if offer:
            records.append(offer)
            if len(records) >= limit:
                break
    return records

def serve(spool, port):
    from aiohttp import web
    token = os.environ.get("TELEDRIVE_INBOX_TOKEN", "")
    if len(token) < 32 or len(token) > 256 or not token.isascii() or not all(c.isalnum() or c in "-_" for c in token):
        raise ValueError("Set a strong random device pairing token in the environment")

    @web.middleware
    async def auth(request, handler):
        received = request.headers.get("Authorization", "")
        if not hmac.compare_digest(received.encode(), ("Bearer " + token).encode()):
            raise web.HTTPUnauthorized()
        return await handler(request)

    async def files(request):
        ident = request.match_info["id"]
        if not load_offer(spool, ident):
            raise web.HTTPNotFound()
        return web.FileResponse(spool / (ident + ".data"), headers={
            "Cache-Control": "private, no-store", "X-Content-Type-Options": "nosniff"
        })

    async def offers(request):
        ws = web.WebSocketResponse(heartbeat=25, max_msg_size=4096)
        await ws.prepare(request)
        sent = set()
        async def publish():
            while not ws.closed:
                for manifest in sorted(spool.glob("*.json")):
                    ident = manifest.stem
                    if ident not in sent and (offer := load_offer(spool, ident)):
                        await ws.send_json(offer)
                        sent.add(ident)
                await asyncio.sleep(2)
        task = asyncio.create_task(publish())
        try:
            async for msg in ws:
                # This endpoint sends file offers only; it accepts no commands.
                pass
        finally:
            task.cancel()
            await asyncio.gather(task, return_exceptions=True)
        return ws

    async def offer_page(request):
        # A bounded, authenticated metadata-only snapshot for Android's periodic worker.
        try:
            records = list_offers(spool, request.query.get("after", ""))
        except ValueError:
            raise web.HTTPBadRequest()
        return web.json_response(records, headers={"Cache-Control": "private, no-store"})

    app = web.Application(middlewares=[auth], client_max_size=4096)
    app.router.add_get("/ws", offers)
    app.router.add_get("/offers", offer_page)
    app.router.add_get("/files/{id}", files)
    # TLS termination must be provided by the owner's existing HTTPS reverse proxy.
    web.run_app(app, host="127.0.0.1", port=port, access_log=None)

def main():
    os.umask(0o077)
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--spool", required=True, type=Path)
    sub = parser.add_subparsers(dest="command", required=True)
    add = sub.add_parser("stage")
    add.add_argument("file", type=Path)
    add.add_argument("--folder", default="")
    run = sub.add_parser("serve")
    run.add_argument("--port", type=int, default=8843)
    remove = sub.add_parser("remove")
    remove.add_argument("id")
    args = parser.parse_args()
    spool = prepare_spool(args.spool)
    if args.command == "stage":
        print(json.dumps(stage(spool, args.file, args.folder)))
    elif args.command == "serve":
        serve(spool, args.port)
    elif args.command == "remove":
        if str(uuid.UUID(args.id)) != args.id:
            raise ValueError("Invalid offer ID")
        for suffix in (".json", ".data"):
            (spool / (args.id + suffix)).unlink(missing_ok=True)

if __name__ == "__main__":
    main()
