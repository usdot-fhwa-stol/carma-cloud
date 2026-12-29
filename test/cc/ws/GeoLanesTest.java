package cc.ws;

import cc.test.Check;
import java.nio.file.Path;
import javax.servlet.http.HttpServletResponse;


/**
 * Tests GET /api/geolanes/&lt;id&gt; with valid ids, traversal and linked
 * folders, so that an id cannot reach a file outside the configured folder.
 */
public final class GeoLanesTest
{
	private static final String ID = "/fe2d51d4/1ee221e4/11622958/2c49f584";


	private GeoLanesTest()
	{
	}


	public static void run()
		throws Exception
	{
		Path oTmp = Check.tempDir("geolanestest");
		try
		{
			GeoLanes oGeoLanes = new GeoLanes();
			oGeoLanes.m_sBaseDir = oTmp.resolve("geolanes").toString() + "/";
			Check.write(oTmp.resolve("geolanes" + ID), "{\"lanes\":1}");
			Check.write(oTmp.resolve("secret.txt"), "secret");

			Check.Response oRes = get(oGeoLanes, "/api/geolanes" + ID);
			Check.that("valid id returns 200 with the lanes", oRes.m_nStatus == HttpServletResponse.SC_OK && oRes.body().equals("{\"lanes\":1}"));
			oRes = get(oGeoLanes, "/api/geolanes/00000000/00000000/00000000/00000000");
			Check.that("valid id without a file returns 200 with no body (as before)", oRes.m_nStatus == HttpServletResponse.SC_OK && oRes.body().isEmpty());

			for (String sUri : new String[]{"/api/geolanes/a/../../../secret.txt", "/api/geolanes/a/b/c/../../../../secret.txt",
				"/api/geolanes" + ID.toUpperCase(), "/api/geolanes/fe2d51d4/1ee221e4/11622958/2c49f58g", "/x"})
			{
				oRes = get(oGeoLanes, sUri);
				Check.that(sUri + " returns 400", oRes.m_nStatus == HttpServletResponse.SC_BAD_REQUEST && oRes.body().isEmpty());
			}

			Path oOutside = Check.write(oTmp.resolve("outside/11622958/2c49f584"), "secret").getParent().getParent();
			if (Check.symlink(oTmp.resolve("geolanes/abcdef01/1ee221e4"), oOutside))
			{
				oRes = get(oGeoLanes, "/api/geolanes/abcdef01/1ee221e4/11622958/2c49f584");
				Check.that("id whose folder is linked outside returns 400 without contents", oRes.m_nStatus == HttpServletResponse.SC_BAD_REQUEST && oRes.body().isEmpty());
			}
			else
				Check.skip("id whose folder is linked outside returns 400", "this system cannot create symbolic links");
		}
		finally
		{
			Check.deleteTree(oTmp);
		}
	}


	private static Check.Response get(GeoLanes oGeoLanes, String sUri)
		throws Exception
	{
		Check.Response oRes = new Check.Response();
		oGeoLanes.doGet(Check.request(sUri), oRes.proxy());
		return oRes;
	}
}
