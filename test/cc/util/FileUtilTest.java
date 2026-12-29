package cc.util;

import cc.test.TestUtil;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;


/**
 * Tests FileUtil.resolveUnder, which keeps a path from a request inside its
 * folder: valid paths, traversal, invalid input and symbolic links.
 */
public final class FileUtilTest
{
	@Test
	void resolveUnder()
		throws Exception
	{
		Path oTmp = TestUtil.tempDir("fileutiltest");
		try
		{
			Path oBase = oTmp.resolve("base");
			String sBase = oBase.toString() + "/";
			Path oInside = TestUtil.write(oBase.resolve("sub/inside.txt"), "inside");
			Path oOutside = TestUtil.write(oTmp.resolve("outside/secret.txt"), "secret");
			TestUtil.write(oTmp.resolve("base2/x.txt"), "sibling");

			// valid paths
			assertTrue(oInside.equals(FileUtil.resolveUnder(sBase, "sub/inside.txt")), "relative file inside is accepted");
			assertTrue(oInside.equals(FileUtil.resolveUnder(sBase, oInside.toString())), "absolute path inside is accepted");
			assertTrue(oInside.equals(FileUtil.resolveUnder(oBase.toString(), "sub/inside.txt")), "base given without a trailing slash works");
			assertTrue(oInside.equals(FileUtil.resolveUnder(sBase, "sub/../sub/inside.txt")), "\"..\" that stays inside is accepted");
			Path oMissing = FileUtil.resolveUnder(sBase, "sub/missing.txt");
			assertTrue(oBase.resolve("sub/missing.txt").equals(oMissing) && !Files.exists(oMissing), "missing file inside is accepted (callers answer 404)");
			assertTrue(oBase.resolve("new/dir/f.txt").equals(FileUtil.resolveUnder(sBase, "new/dir/f.txt")), "file in a missing folder inside is accepted");

			// traversal
			assertTrue(FileUtil.resolveUnder(sBase, "../outside/secret.txt") == null, "../ escape is rejected");
			assertTrue(FileUtil.resolveUnder(sBase, "../../etc/passwd") == null, "../../etc/passwd is rejected");
			assertTrue(FileUtil.resolveUnder(sBase, "sub/../../outside/secret.txt") == null, "escape after a folder is rejected");
			assertTrue(FileUtil.resolveUnder(sBase, oOutside.toString()) == null, "absolute path outside is rejected");
			assertTrue(FileUtil.resolveUnder(sBase, "/etc/passwd") == null, "/etc/passwd is rejected");
			assertTrue(FileUtil.resolveUnder(sBase, oTmp.resolve("base2/x.txt").toString()) == null, "sibling folder starting with the base name is rejected");
			assertTrue(FileUtil.resolveUnder(sBase, ".") == null && FileUtil.resolveUnder(sBase, "sub/..") == null, "the base folder itself is rejected");

			// invalid input
			assertTrue(FileUtil.resolveUnder(sBase, "sub/a\u0000b") == null, "NUL character is rejected");
			assertTrue(FileUtil.resolveUnder(sBase, null) == null, "null path is rejected");
			assertTrue(FileUtil.resolveUnder(sBase, "") == null, "empty path is rejected");
			assertTrue(FileUtil.resolveUnder(null, "sub/inside.txt") == null, "null base is rejected");

			symlinks(oTmp, oBase, sBase, oInside, oOutside);
		}
		finally
		{
			TestUtil.deleteTree(oTmp);
		}
	}


	private static void symlinks(Path oTmp, Path oBase, String sBase, Path oInside, Path oOutside)
		throws Exception
	{
		if (!TestUtil.symlink(oBase.resolve("link-out.txt"), oOutside))
		{
			TestUtil.skip("this system cannot create symbolic links");
			return;
		}
		assertTrue(FileUtil.resolveUnder(sBase, "link-out.txt") == null, "link to a file outside is rejected");

		TestUtil.symlink(oBase.resolve("dir-out"), oOutside.getParent());
		assertTrue(FileUtil.resolveUnder(sBase, "dir-out/secret.txt") == null, "file reached through a linked folder outside is rejected");
		assertTrue(FileUtil.resolveUnder(sBase, "dir-out/new.txt") == null, "missing file in a linked folder outside is rejected");
		assertTrue(FileUtil.resolveUnder(sBase, "dir-out") == null, "linked folder outside is rejected");

		TestUtil.symlink(oBase.resolve("dangling"), oTmp.resolve("outside/does-not-exist.txt"));
		assertTrue(FileUtil.resolveUnder(sBase, "dangling") == null, "link to a missing file is rejected");

		TestUtil.symlink(oBase.resolve("link-in.txt"), oInside);
		assertTrue(oInside.equals(FileUtil.resolveUnder(sBase, "link-in.txt")), "link to a file inside is accepted and returns the real file");

		TestUtil.symlink(oBase.resolve("link-up"), oBase);
		assertTrue(FileUtil.resolveUnder(sBase, "link-up") == null, "link back to the base folder is rejected");
		assertTrue(oInside.equals(FileUtil.resolveUnder(sBase, "link-up/sub/inside.txt")), "file through a link back into the base folder is accepted");

		Path oLinkedBase = oTmp.resolve("linked-base");
		TestUtil.symlink(oLinkedBase, oBase);
		assertTrue(oInside.equals(FileUtil.resolveUnder(oLinkedBase.toString(), "sub/inside.txt")), "base folder that is itself a link still accepts files inside");
		assertTrue(FileUtil.resolveUnder(oLinkedBase.toString(), "link-out.txt") == null, "base folder that is itself a link still rejects links outside");
	}
}
