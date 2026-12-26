import asyncio
import sys
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import Mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "app/src/main/python"))
from recovery import issue, monitored, remember_filename


class RecoveryTests(unittest.IsolatedAsyncioTestCase):
    def test_retry_classification(self):
        disk = SimpleNamespace(msg="Insufficient Free Space", code=None)
        limit = SimpleNamespace(msg="Too many requests", code=429)
        timeout = SimpleNamespace(msg="Timeout", code=None)
        missing = SimpleNamespace(msg="Not found", code=404)
        self.assertEqual(issue([timeout, limit, disk]), "storage")
        self.assertEqual(issue([timeout, limit]), "limited")
        self.assertEqual(issue([timeout]), "network")
        self.assertEqual(issue([missing]), "")
        self.assertEqual(issue([]), "")

    async def test_stop_unwinds_before_returning(self):
        closed = asyncio.Event()

        async def work():
            try:
                await asyncio.sleep(5)
            finally:
                closed.set()

        control = Mock()
        control.shouldStop.return_value = True
        with self.assertRaises(asyncio.CancelledError):
            await asyncio.wait_for(monitored(work(), control), 2)
        self.assertTrue(closed.is_set())

    async def test_monitor_returns_result(self):
        self.assertEqual(await monitored(asyncio.sleep(0, result=42), None), 42)

    async def test_filename_fix_scoped_to_run(self):
        class History:
            async def insert_incompleted(self, domain, media_item):
                return media_item.download_filename

        history = History()
        item = SimpleNamespace(download_filename=None)
        with remember_filename(History):
            self.assertEqual(await history.insert_incompleted("", item), "")
            self.assertIsNone(item.download_filename)
            item.download_filename = "resolved.jpg"
            self.assertEqual(await history.insert_incompleted("", item), "resolved.jpg")
        item.download_filename = None
        self.assertIsNone(await history.insert_incompleted("", item))
