package cc.ws;

import cc.test.Check;
import java.nio.file.Path;
import javax.servlet.http.HttpServletResponse;


/**
 * Tests WxPoly: the bounding box check, and that a weather area is created
 * only with a valid login (missing, unknown, expired and valid tokens).
 */
public final class WxPolyTest
{
	private static final String BBOX = "-77.1500000,38.9500000,-77.1400000,38.9600000";


	private WxPolyTest()
	{
	}


	public static void run()
		throws Exception
	{
		boundingBox();
		sessions();
	}


	private static void boundingBox()
	{
		Check.that("bbox in the UI format is accepted", WxPoly.isValidBoundingBox(BBOX));
		Check.that("bbox in reversed corner order is accepted (old behavior kept)", WxPoly.isValidBoundingBox("-77.14,38.96,-77.15,38.95"));
		Check.that("bbox at the coordinate limits is accepted", WxPoly.isValidBoundingBox("-180,-90,180,90"));
		Check.that("bbox with three values is rejected", !WxPoly.isValidBoundingBox("-77.15,38.95,-77.14"));
		Check.that("bbox with five values is rejected", !WxPoly.isValidBoundingBox(BBOX + ",1"));
		Check.that("bbox with an empty value is rejected", !WxPoly.isValidBoundingBox("-77.15,38.95,,38.96"));
		Check.that("bbox with a trailing comma is rejected", !WxPoly.isValidBoundingBox(BBOX + ","));
		Check.that("bbox with two trailing commas is rejected", !WxPoly.isValidBoundingBox("-77.15,38.95,-77.14,38.96,,"));
		Check.that("bbox with a leading comma is rejected", !WxPoly.isValidBoundingBox("," + BBOX));
		Check.that("bbox with text is rejected", !WxPoly.isValidBoundingBox("a,b,c,d"));
		Check.that("bbox with NaN is rejected", !WxPoly.isValidBoundingBox("NaN,38.95,-77.14,38.96"));
		Check.that("bbox with Infinity is rejected", !WxPoly.isValidBoundingBox("-77.15,Infinity,-77.14,38.96"));
		Check.that("bbox with -Infinity is rejected", !WxPoly.isValidBoundingBox("-77.15,38.95,-Infinity,38.96"));
		Check.that("bbox with longitude over 180 is rejected", !WxPoly.isValidBoundingBox("180.1,38.95,-77.14,38.96"));
		Check.that("bbox with latitude over 90 is rejected", !WxPoly.isValidBoundingBox("-77.15,38.95,-77.14,90.1"));
		Check.that("empty bbox is rejected", !WxPoly.isValidBoundingBox(""));
		Check.that("missing bbox is rejected", !WxPoly.isValidBoundingBox(null));
	}


	private static void sessions()
		throws Exception
	{
		Check.Response oRes = post(null, BBOX);
		Check.that("no token returns 401", oRes.m_nStatus == HttpServletResponse.SC_UNAUTHORIZED);
		oRes = post(null, "not,a,box");
		Check.that("no token with a bad bbox returns 401 (login is checked first)", oRes.m_nStatus == HttpServletResponse.SC_UNAUTHORIZED);
		oRes = post("0123456789abcdef0123456789abcdef", BBOX);
		Check.that("unknown token returns 401", oRes.m_nStatus == HttpServletResponse.SC_UNAUTHORIZED);

		Session oExpired = SessMgr.getSession(Check.request("/api/auth/login"), true);
		oExpired.m_lUpdate = System.currentTimeMillis() - 1000;
		oRes = post(oExpired.m_sToken, BBOX);
		Check.that("expired token returns 401", oRes.m_nStatus == HttpServletResponse.SC_UNAUTHORIZED);

		Session oSess = SessMgr.getSession(Check.request("/api/auth/login"), true);
		oRes = post(oSess.m_sToken, "not,a,box");
		Check.that("valid token with a bad bbox returns 400", oRes.m_nStatus == HttpServletResponse.SC_BAD_REQUEST);
		oRes = post(oSess.m_sToken, BBOX + ",");
		Check.that("valid token with a trailing comma in the bbox returns 400", oRes.m_nStatus == HttpServletResponse.SC_BAD_REQUEST);
		oRes = post(oSess.m_sToken, null);
		Check.that("valid token without a bbox returns 400", oRes.m_nStatus == HttpServletResponse.SC_BAD_REQUEST);

		// a valid request over an area with no controls succeeds and creates nothing
		Path oTmp = Check.tempDir("wxpolytest");
		String sFormat = CtrlTiles.g_sTdFileFormat;
		int nZoom = CtrlTiles.g_nZoom;
		try
		{
			CtrlTiles.g_sTdFileFormat = oTmp.resolve("td").toString() + "/%d/ctrls_%d_%d_%d.bin";
			CtrlTiles.g_nZoom = 17;
			oRes = post(oSess.m_sToken, BBOX);
			Check.that("valid token with a valid bbox returns 200", oRes.m_nStatus == HttpServletResponse.SC_OK);
		}
		finally
		{
			CtrlTiles.g_sTdFileFormat = sFormat;
			CtrlTiles.g_nZoom = nZoom;
			Check.deleteTree(oTmp);
		}
	}


	private static Check.Response post(String sToken, String sBbox)
		throws Exception
	{
		Check.Response oRes = new Check.Response();
		new WxPoly().doPost(Check.request("/api/wxpoly", "token", sToken, "bbox", sBbox), oRes.proxy());
		return oRes;
	}
}
