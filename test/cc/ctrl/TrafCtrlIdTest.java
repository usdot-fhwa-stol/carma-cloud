package cc.ctrl;

import cc.test.TestUtil;
import java.nio.file.Path;
import java.security.SecureRandom;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;


/**
 * Tests TrafCtrl.isValidId and TrafCtrl.getIdFile with generated, malformed
 * and null ids, so that an id sent in a request cannot name a file outside
 * the control directory.
 */
public final class TrafCtrlIdTest
{
	@Test
	void ids()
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
		assertTrue(bAllValid, "1000 ids from TrafCtrl.getId are accepted");
		assertTrue(TrafCtrl.isValidId(TrafCtrl.getId(new byte[16])), "id of all zero bytes is accepted");
		byte[] yOnes = new byte[16];
		java.util.Arrays.fill(yOnes, (byte)-1);
		assertTrue(TrafCtrl.isValidId(TrafCtrl.getId(yOnes)), "id of all 0xff bytes is accepted");
		assertTrue(TrafCtrl.isValidId("/fe2d51d4/1ee221e4/11622958/2c49f584"), "example id from the comment is accepted");

		// malformed ids
		String sId = "/fe2d51d4/1ee221e4/11622958/2c49f584";
		assertTrue(!TrafCtrl.isValidId("/../../../../etc/passwd"), "traversal is rejected");
		assertTrue(!TrafCtrl.isValidId("/fe2d51d4/../11622958/2c49f584"), "\"..\" group is rejected");
		assertTrue(!TrafCtrl.isValidId(sId.toUpperCase()), "uppercase hex is rejected");
		assertTrue(!TrafCtrl.isValidId("/fe2d51d4/1ee221e4/11622958/2c49f58g"), "non-hex character is rejected");
		assertTrue(!TrafCtrl.isValidId(sId.substring(1)), "missing leading slash is rejected");
		assertTrue(!TrafCtrl.isValidId(sId + "/"), "trailing slash is rejected");
		assertTrue(!TrafCtrl.isValidId(sId + "/x"), "trailing data is rejected");
		assertTrue(!TrafCtrl.isValidId(sId + "\n"), "trailing newline is rejected");
		assertTrue(!TrafCtrl.isValidId("/fe2d51d4/1ee221e4/11622958"), "three groups are rejected");
		assertTrue(!TrafCtrl.isValidId(sId + "/2c49f584"), "five groups are rejected");
		assertTrue(!TrafCtrl.isValidId("/fe2d51d4/1ee221e4/11622958/2c49f58"), "short group is rejected");
		assertTrue(!TrafCtrl.isValidId(sId.replace('/', '\\')), "backslashes are rejected");
		assertTrue(!TrafCtrl.isValidId(""), "empty id is rejected");

		// null id
		assertTrue(!TrafCtrl.isValidId(null), "null id is rejected");

		// getIdFile
		Path oTmp = TestUtil.tempDir("trafctrltest");
		try
		{
			String sDir = oTmp.resolve("ctrls").toString();
			assertTrue(oTmp.resolve("ctrls/fe2d51d4/1ee221e4/11622958/2c49f584.bin").equals(TrafCtrl.getIdFile(sDir, sId, ".bin")), "getIdFile builds the file inside the folder");
			assertTrue(oTmp.resolve("ctrls/fe2d51d4/1ee221e4/11622958/2c49f584").equals(TrafCtrl.getIdFile(sDir + "/", sId, "")), "getIdFile without an extension");
			assertTrue(TrafCtrl.getIdFile(sDir, "/../../../../etc/passwd", ".bin") == null, "getIdFile rejects traversal");
			assertTrue(TrafCtrl.getIdFile(sDir, null, ".bin") == null, "getIdFile rejects null");
			Path oOutside = TestUtil.write(oTmp.resolve("outside/11622958/2c49f584.bin"), "secret").getParent().getParent();
			if (TestUtil.symlink(oTmp.resolve("ctrls/fe2d51d4/1ee221e4"), oOutside))
				assertTrue(TrafCtrl.getIdFile(sDir, sId, ".bin") == null, "getIdFile rejects an id folder linked outside");
			else
				TestUtil.skip("this system cannot create symbolic links");
		}
		finally
		{
			TestUtil.deleteTree(oTmp);
		}
	}
}
