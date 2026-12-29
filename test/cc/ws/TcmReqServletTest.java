package cc.ws;

import cc.ctrl.CtrlLineArcs;
import cc.ctrl.TcmReqParserTest;
import cc.ctrl.TrafCtrl;
import cc.ctrl.proc.ProcCtrl;
import cc.geosrv.Mercator;
import cc.geosrv.xodr.XodrUtil;
import cc.test.Http;
import cc.test.TestUtil;
import cc.util.Arrays;
import cc.util.Geo;
import cc.util.RequestUtil;
import cc.util.RequestUtilTest;
import java.io.DataOutputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import javax.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import static org.junit.jupiter.api.Assertions.assertTrue;


/**
 * Tests TcmReqServlet through doPost: the body size limit, request checks,
 * the limit on map tiles, queue saturation and recovery, and the limit on
 * returned controls.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public final class TcmReqServletTest
{
	private static final double LON = -77.15;
	private static final double LAT = 38.95;


	private static Path g_oTmp;
	private static TcmReqServlet g_oServlet;


	@BeforeAll
	static void setUp()
		throws Exception
	{
		TestUtil.initUnits();
		g_oTmp = TestUtil.tempDir("tcmreqtest");
		CtrlTiles.g_sCtrlDir = g_oTmp.resolve("traf_ctrls").toString();
		CtrlTiles.g_sTdFileFormat = g_oTmp.resolve("td").toString() + "/%d/ctrls_%d_%d_%d.bin";
		CtrlTiles.g_nZoom = 16;
		ProcCtrl.setStaticVariables(0.5, CtrlTiles.g_sCtrlDir, CtrlTiles.g_sTdFileFormat, CtrlTiles.g_nZoom);
		new TimeSource(false); // normally created when the servlets start
		g_oServlet = new TcmReqServlet();
		g_oServlet.init(Http.config("maxtiles", "100"));
	}


	@AfterAll
	static void tearDown()
	{
		if (g_oServlet != null)
			g_oServlet.destroy();
		if (g_oTmp != null)
			TestUtil.deleteTree(g_oTmp);
	}


	/**
	 * A request whose one bounds is a 200 m by 100 m box around the test lane.
	 */
	private static String tcr(int nPort, boolean bList)
	{
		double dX = Mercator.lonToMeters(LON) - 50;
		double dY = Mercator.latToMeters(LAT) - 50;
		String sBounds = TcmReqParserTest.bounds(Integer.toString(Geo.toIntDeg(Mercator.xToLon(dX))), Integer.toString(Geo.toIntDeg(Mercator.yToLat(dY))), TcmReqParserTest.offsets(200, 0, 200, 100, 0, 100));
		return TcmReqParserTest.tcr("port=\"" + nPort + "\" list=\"" + bList + "\"", TcmReqParserTest.REQID, "0", sBounds);
	}


	private static TestUtil.Response post(TcmReqServlet oServlet, String sBody, boolean bDeclareLength)
		throws Exception
	{
		TestUtil.Response oRes = new TestUtil.Response();
		oServlet.doPost(Http.post("/carmacloud/tcmreq", sBody, bDeclareLength), oRes.proxy());
		return oRes;
	}


	@Test
	@Order(1)
	void requestChecks()
		throws Exception
	{
		String sBig = tcr(1, false).replace("<reqseq>", "<padding>" + new String(new char[70000]).replace('\0', ' ') + "</padding><reqseq>");
		assertTrue(post(g_oServlet, sBig, true).m_nStatus == HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE, "doPost: a body over 64 KiB returns 413");
		assertTrue(post(g_oServlet, sBig, false).m_nStatus == HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE, "doPost: a body over 64 KiB without Content-Length returns 413");
		assertTrue(post(g_oServlet, "hello", true).m_nStatus == HttpServletResponse.SC_BAD_REQUEST, "doPost: a body that is not XML returns 400");
		assertTrue(post(g_oServlet, TcmReqParserTest.tcr("", TcmReqParserTest.REQID, "0", null), true).m_nStatus == HttpServletResponse.SC_BAD_REQUEST, "doPost: a request without bounds returns 400");
		assertTrue(post(g_oServlet, tcr(1, false).replace("<reqid>" + TcmReqParserTest.REQID + "</reqid>", ""), true).m_nStatus == HttpServletResponse.SC_BAD_REQUEST, "doPost: a request without reqid returns 400");
		assertTrue(post(g_oServlet, tcr(1, false).replace("<?xml version=\"1.0\" encoding=\"UTF-8\"?>", "<?xml version=\"1.0\"?><!DOCTYPE r [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>"), true).m_nStatus == HttpServletResponse.SC_BAD_REQUEST, "doPost: a request with a DOCTYPE returns 400");
		assertTrue(post(g_oServlet, tcr(1, false), true).m_nStatus == HttpServletResponse.SC_OK, "doPost: a valid request is accepted");
	}


	@Test
	@Order(2)
	void tileLimit()
		throws Exception
	{
		String sLon = Integer.toString(Geo.toIntDeg(LON));
		String sLat = Integer.toString(Geo.toIntDeg(LAT));
		String sWide = TcmReqParserTest.tcr("", TcmReqParserTest.REQID, "0", TcmReqParserTest.bounds(sLon, sLat, TcmReqParserTest.offsets(32767, 0, 32767, 32767, 0, 32767)));
		assertTrue(TcmReqServlet.countTiles(new cc.ctrl.TcmReqParser().parseRequest(new java.io.ByteArrayInputStream(sWide.getBytes("UTF-8"))), 16) > 100, "countTiles: a 33 km box at zoom 16 covers more than 100 tiles");
		assertTrue(post(g_oServlet, sWide, true).m_nStatus == HttpServletResponse.SC_BAD_REQUEST, "doPost: bounds that cover more tiles than maxtiles return 400");

		String sHuge = TcmReqParserTest.tcr("", TcmReqParserTest.REQID, "3", TcmReqParserTest.bounds(sLon, sLat, TcmReqParserTest.offsets(32767, -32768, 32767, 32767, -32768, 32767)));
		TcmReqServlet oDefault = new TcmReqServlet();
		oDefault.init(Http.config());
		try
		{
			assertTrue(post(oDefault, sHuge, true).m_nStatus == HttpServletResponse.SC_BAD_REQUEST, "doPost: with the default maxtiles, bounds 65000 km wide return 400");
			assertTrue(post(oDefault, sWide, true).m_nStatus == HttpServletResponse.SC_OK, "doPost: with the default maxtiles, the 33 km box is accepted");
		}
		finally
		{
			oDefault.destroy();
		}
		long lMany = TcmReqServlet.countTiles(new cc.ctrl.TcmReqParser().parseRequest(new java.io.ByteArrayInputStream(sHuge.getBytes("UTF-8"))), 23); // the deepest zoom Mercator supports
		assertTrue(lMany > 50000 && lMany <= (1L << 23) * (1L << 23), "countTiles: tiles are counted without overflow and limited to the map (" + lMany + ")");
	}


	@Test
	@Order(3)
	void saturation()
		throws Exception
	{
		Field oField = TcmReqServlet.class.getDeclaredField("m_oExecutor");
		oField.setAccessible(true);
		ThreadPoolExecutor oOriginal = (ThreadPoolExecutor)oField.get(g_oServlet);
		ThreadPoolExecutor oPool = RequestUtil.newBoundedPool("tcmreqtest", 1, 1);
		oField.set(g_oServlet, oPool);
		try
		{
			CountDownLatch oStarted = new CountDownLatch(1);
			CountDownLatch oRelease = new CountDownLatch(1);
			oPool.execute(() ->
			{
				oStarted.countDown();
				RequestUtilTest.awaitQuietly(oRelease);
			});
			oStarted.await(5, TimeUnit.SECONDS);
			oPool.execute(() -> {}); // fills the queue

			String sValid = tcr(1, false); // no controls are written yet, so processing it sends nothing
			assertTrue(post(g_oServlet, sValid, true).m_nStatus == HttpServletResponse.SC_SERVICE_UNAVAILABLE, "doPost: with every thread busy and the queue full, a request returns 503");
			assertTrue(post(g_oServlet, "hello", true).m_nStatus == HttpServletResponse.SC_BAD_REQUEST, "doPost: an invalid request still returns 400 while the queue is full");
			oRelease.countDown();
			assertTrue(RequestUtilTest.waitIdle(oPool, 5000), "doPost: the queue empties once a thread is free");
			assertTrue(post(g_oServlet, sValid, true).m_nStatus == HttpServletResponse.SC_OK, "doPost: requests are accepted again after the queue empties");
		}
		finally
		{
			oField.set(g_oServlet, oOriginal);
			oPool.shutdownNow();
		}
	}


	/**
	 * Writes three controls on a lane and their tile index, then sends a
	 * request for them in list mode to a local receiver standing in for the
	 * vehicle.
	 */
	@Test
	@Order(4)
	void controlLimit()
		throws Exception
	{
		ArrayList<Integer> nVtypes = new ArrayList();
		nVtypes.add(0);
		ArrayList<TrafCtrl> oCtrls = new ArrayList();
		for (int nIndex = 0; nIndex < 3; nIndex++)
		{
			TrafCtrl oCtrl = new TrafCtrl("maxspeed", 25 + nIndex, nVtypes, 0, 0, lane(nIndex * 10.0).m_dLineArcs, "limit" + nIndex, false, ProcCtrl.CC);
			oCtrl.write(ProcCtrl.g_sTrafCtrlDir, ProcCtrl.g_dExplodeStep, ProcCtrl.g_nDefaultZoom, ProcCtrl.CC);
			oCtrls.add(oCtrl);
		}
		int[] nTile = new int[2];
		Mercator.getInstance().metersToTile(Mercator.lonToMeters(LON) + 50, Mercator.latToMeters(LAT) + 10, CtrlTiles.g_nZoom, nTile);
		Path oIndex = g_oTmp.resolve(String.format("td/%d/ctrls_%d_%d_%d.bin.ndx", nTile[0], CtrlTiles.g_nZoom, nTile[0], nTile[1]));
		Files.createDirectories(oIndex.getParent());
		try (DataOutputStream oOut = new DataOutputStream(Files.newOutputStream(oIndex, StandardOpenOption.CREATE, StandardOpenOption.APPEND)))
		{
			for (TrafCtrl oCtrl : oCtrls)
				oCtrl.writeIndex(oOut);
		}

		assertTrue(countSent(Http.config()) == 3, "controls: a request returns every matching control when they are within maxctrls");
		assertTrue(countSent(Http.config("maxctrls", "2")) == 2, "controls: a request returns at most maxctrls controls");
	}


	/**
	 * Sends the lane request to a new servlet and counts the controls the
	 * receiver gets.
	 *
	 * @return the number of controls, or -1 if nothing arrived
	 */
	private static int countSent(javax.servlet.ServletConfig oConfig)
		throws Exception
	{
		TcmReqServlet oServlet = new TcmReqServlet();
		oServlet.init(oConfig);
		try (Http.Receiver oReceiver = new Http.Receiver())
		{
			TestUtil.Response oRes = post(oServlet, tcr(oReceiver.port(), true), true);
			if (oRes.m_nStatus != HttpServletResponse.SC_OK)
				return -1;
			Http.Received oSent = oReceiver.next(20000);
			if (oSent == null)
				return -1;
			String sList = oSent.text();
			return sList.split("<TrafficControlMessage>", -1).length - 1;
		}
		finally
		{
			oServlet.destroy();
		}
	}


	/**
	 * A straight 100 m driving lane going east from the test point.
	 *
	 * @param dNorth how far north of the test point the lane is, in meters
	 */
	private static CtrlLineArcs lane(double dNorth)
	{
		double dX = Mercator.lonToMeters(LON);
		double dY = Mercator.latToMeters(LAT) + dNorth;
		double[] dCenter = Arrays.newDoubleArray();
		dCenter = Arrays.add(dCenter, new double[]{Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE});
		for (int nStep = 0; nStep <= 10; nStep++)
		{
			dCenter = Arrays.addAndUpdate(dCenter, dX + nStep * 10.0, dY);
			dCenter = Arrays.add(dCenter, 3.6);
		}
		return new CtrlLineArcs(1, 0, -1, -1, XodrUtil.getLaneType("driving"), dCenter, 0.1);
	}
}
