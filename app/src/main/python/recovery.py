"""Cancel the upstream asyncio task cooperatively, keeping its normal cleanup."""
import asyncio
import contextlib


def issue(errors):
    for error in errors:
        message = error.msg.lower()
        if any(x in message for x in ("insufficient free space", "no space left", "disk is full")):
            return "storage"
    if any(e.code == 429 or "rate limit" in e.msg.lower() for e in errors):
        return "limited"
    if any(e.code in (408, 500, 502, 503, 504) or
           any(x in e.msg.lower() for x in ("timeout", "timed out", "connection", "dns"))
           for e in errors):
        return "network"
    return ""


async def monitored(coro, control):
    task = asyncio.current_task()

    async def watch():
        while True:
            await asyncio.sleep(0.4)
            if control.shouldStop():
                task.cancel()
                return

    watcher = asyncio.create_task(watch())
    try:
        return await coro
    finally:
        watcher.cancel()
        with contextlib.suppress(asyncio.CancelledError):
            await watcher


@contextlib.contextmanager
def remember_filename(table):
    # Pinned CDL inserts NULL, but its later filename update only matches ''.
    # Normalize new records so the next run can associate the .part with its URL.
    original = table.insert_incompleted

    async def insert(self, domain, media_item):
        name = media_item.download_filename
        if name is None:
            media_item.download_filename = ""
        try:
            return await original(self, domain, media_item)
        finally:
            media_item.download_filename = name

    table.insert_incompleted = insert
    try:
        yield
    finally:
        table.insert_incompleted = original


@contextlib.contextmanager
def recoverable(control):
    if control is None:
        yield
        return
    from cyberdrop_dl import aio, stats
    from cyberdrop_dl.database.history import HistoryTable
    run, report = aio.run, stats.print_errors

    def errors(scrape_errors, download_errors):
        control.issue(issue((*scrape_errors, *download_errors)))
        return report(scrape_errors, download_errors)

    aio.run = lambda coro: run(monitored(coro, control))
    stats.print_errors = errors
    try:
        with remember_filename(HistoryTable):
            yield
    finally:
        aio.run, stats.print_errors = run, report
