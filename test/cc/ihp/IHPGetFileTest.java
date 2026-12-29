package cc.ihp;

import cc.test.Check;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.json.JSONObject;


/**
 * Tests IHP.getFile with valid, missing, traversal and linked paths, so that
 * a requested file cannot be read from outside the base directory.
 */
public final class IHPGetFileTest
{
	private IHPGetFileTest()
	{
	}


	public static void run()
		throws Exception
	{
		Path oTmp = Check.tempDir("ihptest");
		try
		{
			Path oBase = oTmp.resolve("ihp");
			Check.write(oBase.resolve("202601/20260115/ihplog_20260115_120000.csv"), "a,b\n1,2\n");
			Path oSecret = Check.write(oTmp.resolve("secret.txt"), "secret");

			IHP oIhp = new IHP();
			Field oBaseDir = IHP.class.getDeclaredField("m_sBaseDir");
			oBaseDir.setAccessible(true);
			oBaseDir.set(oIhp, oBase.toString() + "/");
			Method oGetFile = IHP.class.getDeclaredMethod("getFile", HttpServletRequest.class, JSONObject.class);
			oGetFile.setAccessible(true);

			JSONObject oJson = new JSONObject();
			int nStatus = getFile(oGetFile, oIhp, "202601/20260115/ihplog_20260115_120000.csv", oJson);
			Check.that("log file inside the folder returns 200 with its contents", nStatus == HttpServletResponse.SC_OK && oJson.getString("csv").equals("a,b\n1,2\n"));

			oJson = new JSONObject();
			nStatus = getFile(oGetFile, oIhp, "202601/missing.csv", oJson);
			Check.that("missing file inside the folder returns 404", nStatus == HttpServletResponse.SC_NOT_FOUND);

			for (String sFile : new String[]{"../secret.txt", "../../etc/passwd", "202601/../../secret.txt", oSecret.toString(), "/etc/passwd", "", null})
			{
				oJson = new JSONObject();
				nStatus = getFile(oGetFile, oIhp, sFile, oJson);
				Check.that("file=" + sFile + " returns 400 without contents", nStatus == HttpServletResponse.SC_BAD_REQUEST && !oJson.has("csv"));
			}

			if (Check.symlink(oBase.resolve("202601/link.csv"), oSecret))
			{
				oJson = new JSONObject();
				nStatus = getFile(oGetFile, oIhp, "202601/link.csv", oJson);
				Check.that("link inside the folder to a file outside returns 400 without contents", nStatus == HttpServletResponse.SC_BAD_REQUEST && !oJson.has("csv"));
			}
			else
				Check.skip("link inside the folder to a file outside returns 400", "this system cannot create symbolic links");
		}
		finally
		{
			Check.deleteTree(oTmp);
		}
	}


	private static int getFile(Method oGetFile, IHP oIhp, String sFile, JSONObject oJson)
		throws Exception
	{
		return (Integer)oGetFile.invoke(oIhp, Check.request("/api/ihp/getFile", "file", sFile), oJson);
	}
}
