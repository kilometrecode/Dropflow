import asyncio
import sys
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import Mock, call, patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "app/src/main/python"))
from file_progress import observe_client


class Client:
    def _make_hook(self, media_item):
        return SimpleNamespace(advance=media_item.advance)

    async def download_file(self, domain, media_item):
        hook = self._make_hook(media_item)
        for n in media_item.chunks:
            await asyncio.sleep(0)
            if n is None:
                raise OSError("disconnected")
            hook.advance(n)
        return True


def file(path, total, *chunks):
    return SimpleNamespace(path=path, size=total, chunks=chunks, advance=Mock(), is_segment=False)


class ProgressTests(unittest.IsolatedAsyncioTestCase):
    async def test_concurrent_files_and_resume(self):
        client, observer = Client(), Mock()
        first = file("a/pic.jpg", 100, 70, 0, 30)
        second = file("b/pic.jpg", None, 25, 15)
        original = Client._make_hook
        with observe_client(Client, observer), patch("file_progress.time", monotonic=Mock(side_effect=range(20))):
            await asyncio.gather(client.download_file("a", first), client.download_file("b", second))
        self.assertIs(Client._make_hook, original)
        self.assertEqual(first.advance.call_args_list, [call(70), call(0), call(30)])
        observer.update.assert_any_call(first.path, 70, 100)
        observer.update.assert_any_call(first.path, 100, 100)
        observer.update.assert_any_call(second.path, 40, 0)
        observer.finish.assert_any_call(first.path, True)
        observer.finish.assert_any_call(second.path, True)

    async def test_failed_read_is_not_completion(self):
        observer = Mock()
        original = Client.download_file
        with self.assertRaises(OSError), observe_client(Client, observer):
            await Client().download_file("a", file("clip.mp4", 1000, 60, None))
        self.assertIs(Client.download_file, original)
        observer.finish.assert_called_once_with("clip.mp4", False)
