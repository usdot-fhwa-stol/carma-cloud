package cc.ws;

import cc.test.TestUtil;
import java.nio.file.Path;
import javax.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;


/**
 * Tests GET /api/geolanes/&lt;id&gt; with valid ids, traversal and linked
 * folders, so that an id cannot reach a file outside the configured folder.
 */
public final class GeoLanesTest
{
	private static final String ID = "/fe2d51d4/1ee221e4/11622958/2c49f584";


	@Test
	void lanePaths()
		throws Exception
	{
		Path oTmp = TestUtil.tempDir("geolanestest");
		try
		{
			GeoLanes oGeoLanes = new GeoLanes();
			oGeoLanes.m_sBaseDir = oTmp.resolve("geolanes").toString() + "/";
			TestUtil.write(oTmp.resolve("geolanes" + ID), "{\"lanes\":1}");
			TestUtil.write(oTmp.resolve("secret.txt"), "secret");

			TestUtil.Response oRes = get(oGeoLanes, "/api/geolanes" + ID);
			assertTrue(oRes.m_nStatus == HttpServletResponse.SC_OK && oRes.body().equals("{\"lanes\":1}"), "valid id returns 200 with the lanes");
			oRes = get(oGeoLanes, "/api/geolanes/00000000/00000000/00000000/00000000");
			assertTrue(oRes.m_nStatus == HttpServletResponse.SC_OK && oRes.body().isEmpty(), "valid id without a file returns 200 with no body (as before)");

			for (String sUri : new String[]{"/api/geolanes/a/../../../secret.txt", "/api/geolanes/a/b/c/../../../../secret.txt",
				"/api/geolanes" + ID.toUpperCase(), "/api/geolanes/fe2d51d4/1ee221e4/11622958/2c49f58g", "/x"})
			{
				oRes = get(oGeoLanes, sUri);
				assertTrue(oRes.m_nStatus == HttpServletResponse.SC_BAD_REQUEST && oRes.body().isEmpty(), sUri + " returns 400");
			}

			Path oOutside = TestUtil.write(oTmp.resolve("outside/11622958/2c49f584"), "secret").getParent().getParent();
			if (TestUtil.symlink(oTmp.resolve("geolanes/abcdef01/1ee221e4"), oOutside))
			{
				oRes = get(oGeoLanes, "/api/geolanes/abcdef01/1ee221e4/11622958/2c49f584");
				assertTrue(oRes.m_nStatus == HttpServletResponse.SC_BAD_REQUEST && oRes.body().isEmpty(), "id whose folder is linked outside returns 400 without contents");
			}
			else
				TestUtil.skip("this system cannot create symbolic links");
		}
		finally
		{
			TestUtil.deleteTree(oTmp);
		}
	}


	private static TestUtil.Response get(GeoLanes oGeoLanes, String sUri)
		throws Exception
	{
		TestUtil.Response oRes = new TestUtil.Response();
		oGeoLanes.doGet(TestUtil.request(sUri), oRes.proxy());
		return oRes;
	}
}
