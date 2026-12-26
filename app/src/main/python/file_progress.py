"""Adapt Cyberdrop-DL's byte hook for one embedded CLI run."""
import contextlib
import time


@contextlib.contextmanager
def track_files(observer):
    if observer is None:
        yield
        return
    from cyberdrop_dl.network.downloads import DownloadClient
    with observe_client(DownloadClient, observer):
        yield


@contextlib.contextmanager
def observe_client(client, observer):
    # There is only one engine batch. Keep upstream's speed and validation hooks intact.
    make_hook = client._make_hook
    download_file = client.download_file

    def make_observed_hook(self, media_item):
        hook = make_hook(self, media_item)
        if media_item.is_segment:
            return hook
        advance = hook.advance
        path = str(media_item.path)
        total = int(media_item.size or 0)
        received = 0
        last = time.monotonic()
        observer.update(path, received, total)

        def on_bytes(amount=1):
            nonlocal received, last
            advance(amount)
            received += amount  # upstream sends the resume offset first
            now = time.monotonic()
            if amount and (now - last >= 0.15 or received == total):
                observer.update(path, received, total)
                last = now

        hook.advance = on_bytes
        return hook

    async def download(self, domain, media_item):
        success = False
        try:
            success = await download_file(self, domain, media_item)
            return success
        finally:
            # Hook exit alone can also indicate a failed read. Wait for validation and move.
            if not media_item.is_segment and media_item.path:
                observer.finish(str(media_item.path), bool(success))

    client._make_hook = make_observed_hook
    client.download_file = download
    try:
        yield
    finally:
        client._make_hook = make_hook
        client.download_file = download_file
