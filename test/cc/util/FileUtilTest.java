package cc.util;

import cc.test.Check;
import java.nio.file.Files;
import java.nio.file.Path;


/**
 * Tests FileUtil.resolveUnder, which keeps a path from a request inside its
 * folder: valid paths, traversal, invalid input and symbolic links.
 */
public final class FileUtilTest
{
	private FileUtilTest()
	{
	}


	public static void run()
		throws Exception
	{
		Path oTmp = Check.tempDir("fileutiltest");
		try
		{
			Path oBase = oTmp.resolve("base");
			String sBase = oBase.toString() + "/";
			Path oInside = Check.write(oBase.resolve("sub/inside.txt"), "inside");
			Path oOutside = Check.write(oTmp.resolve("outside/secret.txt"), "secret");
			Check.write(oTmp.resolve("base2/x.txt"), "sibling");

			// valid paths
			Check.that("relative file inside is accepted", oInside.equals(FileUtil.resolveUnder(sBase, "sub/inside.txt")));
			Check.that("absolute path inside is accepted", oInside.equals(FileUtil.resolveUnder(sBase, oInside.toString())));
			Check.that("base given without a trailing slash works", oInside.equals(FileUtil.resolveUnder(oBase.toString(), "sub/inside.txt")));
			Check.that("\"..\" that stays inside is accepted", oInside.equals(FileUtil.resolveUnder(sBase, "sub/../sub/inside.txt")));
			Path oMissing = FileUtil.resolveUnder(sBase, "sub/missing.txt");
			Check.that("missing file inside is accepted (callers answer 404)", oBase.resolve("sub/missing.txt").equals(oMissing) && !Files.exists(oMissing));
			Check.that("file in a missing folder inside is accepted", oBase.resolve("new/dir/f.txt").equals(FileUtil.resolveUnder(sBase, "new/dir/f.txt")));

			// traversal
			Check.that("../ escape is rejected", FileUtil.resolveUnder(sBase, "../outside/secret.txt") == null);
			Check.that("../../etc/passwd is rejected", FileUtil.resolveUnder(sBase, "../../etc/passwd") == null);
			Check.that("escape after a folder is rejected", FileUtil.resolveUnder(sBase, "sub/../../outside/secret.txt") == null);
			Check.that("absolute path outside is rejected", FileUtil.resolveUnder(sBase, oOutside.toString()) == null);
			Check.that("/etc/passwd is rejected", FileUtil.resolveUnder(sBase, "/etc/passwd") == null);
			Check.that("sibling folder starting with the base name is rejected", FileUtil.resolveUnder(sBase, oTmp.resolve("base2/x.txt").toString()) == null);
			Check.that("the base folder itself is rejected", FileUtil.resolveUnder(sBase, ".") == null && FileUtil.resolveUnder(sBase, "sub/..") == null);

			// invalid input
			Check.that("NUL character is rejected", FileUtil.resolveUnder(sBase, "sub/a\u0000b") == null);
			Check.that("null path is rejected", FileUtil.resolveUnder(sBase, null) == null);
			Check.that("empty path is rejected", FileUtil.resolveUnder(sBase, "") == null);
			Check.that("null base is rejected", FileUtil.resolveUnder(null, "sub/inside.txt") == null);

			symlinks(oTmp, oBase, sBase, oInside, oOutside);
		}
		finally
		{
			Check.deleteTree(oTmp);
		}
	}


	private static void symlinks(Path oTmp, Path oBase, String sBase, Path oInside, Path oOutside)
		throws Exception
	{
		if (!Check.symlink(oBase.resolve("link-out.txt"), oOutside))
		{
			Check.skip("symbolic link checks", "this system cannot create symbolic links");
			return;
		}
		Check.that("link to a file outside is rejected", FileUtil.resolveUnder(sBase, "link-out.txt") == null);

		Check.symlink(oBase.resolve("dir-out"), oOutside.getParent());
		Check.that("file reached through a linked folder outside is rejected", FileUtil.resolveUnder(sBase, "dir-out/secret.txt") == null);
		Check.that("missing file in a linked folder outside is rejected", FileUtil.resolveUnder(sBase, "dir-out/new.txt") == null);
		Check.that("linked folder outside is rejected", FileUtil.resolveUnder(sBase, "dir-out") == null);

		Check.symlink(oBase.resolve("dangling"), oTmp.resolve("outside/does-not-exist.txt"));
		Check.that("link to a missing file is rejected", FileUtil.resolveUnder(sBase, "dangling") == null);

		Check.symlink(oBase.resolve("link-in.txt"), oInside);
		Check.that("link to a file inside is accepted and returns the real file", oInside.equals(FileUtil.resolveUnder(sBase, "link-in.txt")));

		Check.symlink(oBase.resolve("link-up"), oBase);
		Check.that("link back to the base folder is rejected", FileUtil.resolveUnder(sBase, "link-up") == null);
		Check.that("file through a link back into the base folder is accepted", oInside.equals(FileUtil.resolveUnder(sBase, "link-up/sub/inside.txt")));

		Path oLinkedBase = oTmp.resolve("linked-base");
		Check.symlink(oLinkedBase, oBase);
		Check.that("base folder that is itself a link still accepts files inside", oInside.equals(FileUtil.resolveUnder(oLinkedBase.toString(), "sub/inside.txt")));
		Check.that("base folder that is itself a link still rejects links outside", FileUtil.resolveUnder(oLinkedBase.toString(), "link-out.txt") == null);
	}
}
