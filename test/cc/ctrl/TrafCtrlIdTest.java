package cc.ctrl;

import cc.test.Check;
import java.nio.file.Path;
import java.security.SecureRandom;


/**
 * Tests TrafCtrl.isValidId and TrafCtrl.getIdFile with generated, malformed
 * and null ids, so that an id sent in a request cannot name a file outside
 * the control directory.
 */
public final class TrafCtrlIdTest
{
	private TrafCtrlIdTest()
	{
	}


	public static void run()
		throws Exception
	{
		// generated ids
		SecureRandom oRng = new SecureRandom();
		boolean bAllValid = true;
		for (int nIndex = 0; nIndex < 1000; nIndex++)
		{
			byte[] yId = new byte[16];
			oRng.nextBytes(yId);
			bAllValid &= TrafCtrl.isValidId(TrafCtrl.getId(yId));
		}
		Check.that("1000 ids from TrafCtrl.getId are accepted", bAllValid);
		Check.that("id of all zero bytes is accepted", TrafCtrl.isValidId(TrafCtrl.getId(new byte[16])));
		byte[] yOnes = new byte[16];
		java.util.Arrays.fill(yOnes, (byte)-1);
		Check.that("id of all 0xff bytes is accepted", TrafCtrl.isValidId(TrafCtrl.getId(yOnes)));
		Check.that("example id from the comment is accepted", TrafCtrl.isValidId("/fe2d51d4/1ee221e4/11622958/2c49f584"));

		// malformed ids
		String sId = "/fe2d51d4/1ee221e4/11622958/2c49f584";
		Check.that("traversal is rejected", !TrafCtrl.isValidId("/../../../../etc/passwd"));
		Check.that("\"..\" group is rejected", !TrafCtrl.isValidId("/fe2d51d4/../11622958/2c49f584"));
		Check.that("uppercase hex is rejected", !TrafCtrl.isValidId(sId.toUpperCase()));
		Check.that("non-hex character is rejected", !TrafCtrl.isValidId("/fe2d51d4/1ee221e4/11622958/2c49f58g"));
		Check.that("missing leading slash is rejected", !TrafCtrl.isValidId(sId.substring(1)));
		Check.that("trailing slash is rejected", !TrafCtrl.isValidId(sId + "/"));
		Check.that("trailing data is rejected", !TrafCtrl.isValidId(sId + "/x"));
		Check.that("trailing newline is rejected", !TrafCtrl.isValidId(sId + "\n"));
		Check.that("three groups are rejected", !TrafCtrl.isValidId("/fe2d51d4/1ee221e4/11622958"));
		Check.that("five groups are rejected", !TrafCtrl.isValidId(sId + "/2c49f584"));
		Check.that("short group is rejected", !TrafCtrl.isValidId("/fe2d51d4/1ee221e4/11622958/2c49f58"));
		Check.that("backslashes are rejected", !TrafCtrl.isValidId(sId.replace('/', '\\')));
		Check.that("empty id is rejected", !TrafCtrl.isValidId(""));

		// null id
		Check.that("null id is rejected", !TrafCtrl.isValidId(null));

		// getIdFile
		Path oTmp = Check.tempDir("trafctrltest");
		try
		{
			String sDir = oTmp.resolve("ctrls").toString();
			Check.that("getIdFile builds the file inside the folder",
				oTmp.resolve("ctrls/fe2d51d4/1ee221e4/11622958/2c49f584.bin").equals(TrafCtrl.getIdFile(sDir, sId, ".bin")));
			Check.that("getIdFile without an extension",
				oTmp.resolve("ctrls/fe2d51d4/1ee221e4/11622958/2c49f584").equals(TrafCtrl.getIdFile(sDir + "/", sId, "")));
			Check.that("getIdFile rejects traversal", TrafCtrl.getIdFile(sDir, "/../../../../etc/passwd", ".bin") == null);
			Check.that("getIdFile rejects null", TrafCtrl.getIdFile(sDir, null, ".bin") == null);
			Path oOutside = Check.write(oTmp.resolve("outside/11622958/2c49f584.bin"), "secret").getParent().getParent();
			if (Check.symlink(oTmp.resolve("ctrls/fe2d51d4/1ee221e4"), oOutside))
				Check.that("getIdFile rejects an id folder linked outside", TrafCtrl.getIdFile(sDir, sId, ".bin") == null);
			else
				Check.skip("getIdFile rejects an id folder linked outside", "this system cannot create symbolic links");
		}
		finally
		{
			Check.deleteTree(oTmp);
		}
	}
}
