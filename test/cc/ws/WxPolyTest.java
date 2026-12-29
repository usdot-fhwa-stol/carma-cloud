package cc.ws;

import cc.test.TestUtil;
import java.nio.file.Path;
import javax.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;


/**
 * Tests WxPoly: the bounding box check, and that a weather area is created
 * only with a valid login (missing, unknown, expired and valid tokens).
 */
public final class WxPolyTest
{
	@BeforeAll
	static void loadUnits()
	{
		TestUtil.initUnits();
	}


	private static final String BBOX = "-77.1500000,38.9500000,-77.1400000,38.9600000";


	@Test
	void boundingBox()
	{
		assertTrue(WxPoly.isValidBoundingBox(BBOX), "bbox in the UI format is accepted");
		assertTrue(WxPoly.isValidBoundingBox("-77.14,38.96,-77.15,38.95"), "bbox in reversed corner order is accepted (old behavior kept)");
		assertTrue(WxPoly.isValidBoundingBox("-180,-90,180,90"), "bbox at the coordinate limits is accepted");
		assertTrue(!WxPoly.isValidBoundingBox("-77.15,38.95,-77.14"), "bbox with three values is rejected");
		assertTrue(!WxPoly.isValidBoundingBox(BBOX + ",1"), "bbox with five values is rejected");
		assertTrue(!WxPoly.isValidBoundingBox("-77.15,38.95,,38.96"), "bbox with an empty value is rejected");
		assertTrue(!WxPoly.isValidBoundingBox(BBOX + ","), "bbox with a trailing comma is rejected");
		assertTrue(!WxPoly.isValidBoundingBox("-77.15,38.95,-77.14,38.96,,"), "bbox with two trailing commas is rejected");
		assertTrue(!WxPoly.isValidBoundingBox("," + BBOX), "bbox with a leading comma is rejected");
		assertTrue(!WxPoly.isValidBoundingBox("a,b,c,d"), "bbox with text is rejected");
		assertTrue(!WxPoly.isValidBoundingBox("NaN,38.95,-77.14,38.96"), "bbox with NaN is rejected");
		assertTrue(!WxPoly.isValidBoundingBox("-77.15,Infinity,-77.14,38.96"), "bbox with Infinity is rejected");
		assertTrue(!WxPoly.isValidBoundingBox("-77.15,38.95,-Infinity,38.96"), "bbox with -Infinity is rejected");
		assertTrue(!WxPoly.isValidBoundingBox("180.1,38.95,-77.14,38.96"), "bbox with longitude over 180 is rejected");
		assertTrue(!WxPoly.isValidBoundingBox("-77.15,38.95,-77.14,90.1"), "bbox with latitude over 90 is rejected");
		assertTrue(!WxPoly.isValidBoundingBox(""), "empty bbox is rejected");
		assertTrue(!WxPoly.isValidBoundingBox(null), "missing bbox is rejected");
	}


	@Test
	void sessions()
		throws Exception
	{
		TestUtil.Response oRes = post(null, BBOX);
		assertTrue(oRes.m_nStatus == HttpServletResponse.SC_UNAUTHORIZED, "no token returns 401");
		oRes = post(null, "not,a,box");
		assertTrue(oRes.m_nStatus == HttpServletResponse.SC_UNAUTHORIZED, "no token with a bad bbox returns 401 (login is checked first)");
		oRes = post("0123456789abcdef0123456789abcdef", BBOX);
		assertTrue(oRes.m_nStatus == HttpServletResponse.SC_UNAUTHORIZED, "unknown token returns 401");

		Session oExpired = SessMgr.getSession(TestUtil.request("/api/auth/login"), true);
		oExpired.m_lUpdate = System.currentTimeMillis() - 1000;
		oRes = post(oExpired.m_sToken, BBOX);
		assertTrue(oRes.m_nStatus == HttpServletResponse.SC_UNAUTHORIZED, "expired token returns 401");

		Session oSess = SessMgr.getSession(TestUtil.request("/api/auth/login"), true);
		oRes = post(oSess.m_sToken, "not,a,box");
		assertTrue(oRes.m_nStatus == HttpServletResponse.SC_BAD_REQUEST, "valid token with a bad bbox returns 400");
		oRes = post(oSess.m_sToken, BBOX + ",");
		assertTrue(oRes.m_nStatus == HttpServletResponse.SC_BAD_REQUEST, "valid token with a trailing comma in the bbox returns 400");
		oRes = post(oSess.m_sToken, null);
		assertTrue(oRes.m_nStatus == HttpServletResponse.SC_BAD_REQUEST, "valid token without a bbox returns 400");

		// a valid request over an area with no controls succeeds and creates nothing
		Path oTmp = TestUtil.tempDir("wxpolytest");
		String sFormat = CtrlTiles.g_sTdFileFormat;
		int nZoom = CtrlTiles.g_nZoom;
		try
		{
			CtrlTiles.g_sTdFileFormat = oTmp.resolve("td").toString() + "/%d/ctrls_%d_%d_%d.bin";
			CtrlTiles.g_nZoom = 17;
			oRes = post(oSess.m_sToken, BBOX);
			assertTrue(oRes.m_nStatus == HttpServletResponse.SC_OK, "valid token with a valid bbox returns 200");
		}
		finally
		{
			CtrlTiles.g_sTdFileFormat = sFormat;
			CtrlTiles.g_nZoom = nZoom;
			TestUtil.deleteTree(oTmp);
		}
	}


	private static TestUtil.Response post(String sToken, String sBbox)
		throws Exception
	{
		TestUtil.Response oRes = new TestUtil.Response();
		new WxPoly().doPost(TestUtil.request("/api/wxpoly", "token", sToken, "bbox", sBbox), oRes.proxy());
		return oRes;
	}
}
