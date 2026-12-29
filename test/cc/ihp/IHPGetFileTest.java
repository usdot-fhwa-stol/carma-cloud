package cc.ihp;

import cc.test.TestUtil;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;


/**
 * Tests IHP.getFile with valid, missing, traversal and linked paths, so that
 * a requested file cannot be read from outside the base directory.
 */
public final class IHPGetFileTest
{
	@Test
	void getFile()
		throws Exception
	{
		Path oTmp = TestUtil.tempDir("ihptest");
		try
		{
			Path oBase = oTmp.resolve("ihp");
			TestUtil.write(oBase.resolve("202601/20260115/ihplog_20260115_120000.csv"), "a,b\n1,2\n");
			Path oSecret = TestUtil.write(oTmp.resolve("secret.txt"), "secret");

			IHP oIhp = new IHP();
			Field oBaseDir = IHP.class.getDeclaredField("m_sBaseDir");
			oBaseDir.setAccessible(true);
			oBaseDir.set(oIhp, oBase.toString() + "/");
			Method oGetFile = IHP.class.getDeclaredMethod("getFile", HttpServletRequest.class, JSONObject.class);
			oGetFile.setAccessible(true);

			JSONObject oJson = new JSONObject();
			int nStatus = getFile(oGetFile, oIhp, "202601/20260115/ihplog_20260115_120000.csv", oJson);
			assertTrue(nStatus == HttpServletResponse.SC_OK && oJson.getString("csv").equals("a,b\n1,2\n"), "log file inside the folder returns 200 with its contents");

			oJson = new JSONObject();
			nStatus = getFile(oGetFile, oIhp, "202601/missing.csv", oJson);
			assertTrue(nStatus == HttpServletResponse.SC_NOT_FOUND, "missing file inside the folder returns 404");

			for (String sFile : new String[]{"../secret.txt", "../../etc/passwd", "202601/../../secret.txt", oSecret.toString(), "/etc/passwd", "", null})
			{
				oJson = new JSONObject();
				nStatus = getFile(oGetFile, oIhp, sFile, oJson);
				assertTrue(nStatus == HttpServletResponse.SC_BAD_REQUEST && !oJson.has("csv"), "file=" + sFile + " returns 400 without contents");
			}

			if (TestUtil.symlink(oBase.resolve("202601/link.csv"), oSecret))
			{
				oJson = new JSONObject();
				nStatus = getFile(oGetFile, oIhp, "202601/link.csv", oJson);
				assertTrue(nStatus == HttpServletResponse.SC_BAD_REQUEST && !oJson.has("csv"), "link inside the folder to a file outside returns 400 without contents");
			}
			else
				TestUtil.skip("this system cannot create symbolic links");
		}
		finally
		{
			TestUtil.deleteTree(oTmp);
		}
	}


	private static int getFile(Method oGetFile, IHP oIhp, String sFile, JSONObject oJson)
		throws Exception
	{
		return (Integer)oGetFile.invoke(oIhp, TestUtil.request("/api/ihp/getFile", "file", sFile), oJson);
	}
}
