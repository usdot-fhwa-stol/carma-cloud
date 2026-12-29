package cc.ws;

import cc.rsu.RSUBoundingbox;
import cc.test.Http;
import cc.test.TestUtil;
import cc.util.RequestUtil;
import cc.util.RequestUtilTest;
import java.lang.reflect.Field;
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
 * Tests RSUServlet through doPost: RSU registration with the V2X Hub port
 * list, required fields, the body size limit, BSM request checks and queue
 * saturation.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public final class RSUServletTest
{
	private static final String POINT = "<point><latitude>389500000</latitude><longitude>-771500000</longitude></point>";


	private static RSUServlet g_oServlet;


	@BeforeAll
	static void setUp()
		throws Exception
	{
		g_oServlet = new RSUServlet();
		g_oServlet.init(Http.config("bsmReqDuration", "60", "bsmReqCheckPeriod", "60", "boundingBoxRadius", "20", "v2xhubPorts", "44444,45000-45010", "bsmThreads", "1", "bsmQueue", "1"));
	}


	@AfterAll
	static void tearDown()
	{
		if (g_oServlet != null)
			g_oServlet.destroy();
	}


	@Test
	void withoutPortsEveryRegistrationIsRefused()
		throws Exception
	{
		RSUServlet oNoPorts = new RSUServlet();
		oNoPorts.init(Http.config("bsmReqDuration", "60", "bsmReqCheckPeriod", "60", "boundingBoxRadius", "20"));
		try
		{
			assertTrue(post(oNoPorts, "register", rsu("rsu-1", "44444")).m_nStatus == HttpServletResponse.SC_BAD_REQUEST, "register: without v2xhubPorts, every registration returns 400");
		}
		finally
		{
			oNoPorts.destroy();
		}
	}


	@Test
	void invalidPortListStopsStartup()
	{
		boolean bRefused = false;
		try
		{
			new RSUServlet().init(Http.config("bsmReqDuration", "60", "bsmReqCheckPeriod", "60", "boundingBoxRadius", "20", "v2xhubPorts", "22-x"));
		}
		catch (javax.servlet.ServletException oEx)
		{
			bRefused = true;
		}
		assertTrue(bRefused, "init: an invalid v2xhubPorts list stops the servlet from starting");
	}


	private static String rsu(String sId, String sPort)
	{
		return "<RSULocationRequest><id>" + sId + "</id><latitude>3895000000</latitude><longitude>-7715000000</longitude><v2xhubPort>" + sPort + "</v2xhubPort></RSULocationRequest>";
	}


	private static String bsm(String sId, String sRoute)
	{
		return "<BSMRequest><id>" + sId + "</id><route>" + sRoute + "</route></BSMRequest>";
	}


	private static TestUtil.Response post(RSUServlet oServlet, String sMethod, String sBody)
		throws Exception
	{
		TestUtil.Response oRes = new TestUtil.Response();
		oServlet.doPost(Http.post("/carmacloud/rsu/" + sMethod, sBody, true), oRes.proxy());
		return oRes;
	}


	private static ArrayList<RSUBoundingbox> rsuList(RSUServlet oServlet)
	{
		return (ArrayList<RSUBoundingbox>)oServlet.getServletContext().getAttribute("RSUList");
	}


	@Test
	@Order(1)
	void registration()
		throws Exception
	{
		assertTrue(post(g_oServlet, "register", rsu("rsu-1", "44444")).m_nStatus == HttpServletResponse.SC_OK, "register: a port in v2xhubPorts returns 200");
		assertTrue(post(g_oServlet, "register", rsu("rsu-2", "45005")).m_nStatus == HttpServletResponse.SC_OK, "register: a port in a v2xhubPorts range returns 200");
		assertTrue(rsuList(g_oServlet) != null && rsuList(g_oServlet).size() == 2, "register: the registered RSUs are listed");

		String[][] sBad = new String[][]
		{
			{"a port not in v2xhubPorts (an SSH tunnel)", rsu("rsu-3", "22")},
			{"a port next to a range", rsu("rsu-3", "45011")},
			{"port 0", rsu("rsu-3", "0")},
			{"port 70000", rsu("rsu-3", "70000")},
			{"a port that is not a number", rsu("rsu-3", "44444abc")},
			{"a port and nothing else", "<RSULocationRequest><v2xhubPort>44444</v2xhubPort></RSULocationRequest>"},
			{"no coordinates", "<RSULocationRequest><id>rsu-3</id><v2xhubPort>44444</v2xhubPort></RSULocationRequest>"},
			{"a DOCTYPE", "<?xml version=\"1.0\"?><!DOCTYPE r [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>" + rsu("&x;", "44444")},
			{"malformed XML", "<RSULocationRequest>"},
		};
		for (String[] sCase : sBad)
		{
			TestUtil.Response oRes = post(g_oServlet, "register", sCase[1]);
			assertTrue(oRes.m_nStatus == HttpServletResponse.SC_BAD_REQUEST && oRes.body().contains("\"error\""), "register: " + sCase[0] + " returns 400 with the reason (" + oRes.body() + ")");
		}
		assertTrue(rsuList(g_oServlet).size() == 2, "register: refused registrations are not listed");

		String sBig = rsu("rsu-3", "44444").replace("<id>", "<padding>" + new String(new char[70000]).replace('\0', ' ') + "</padding><id>");
		assertTrue(post(g_oServlet, "register", sBig).m_nStatus == HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE, "register: a body over 64 KiB returns 413");
	}


	@Test
	@Order(2)
	void bsmRequests()
		throws Exception
	{
		assertTrue(post(g_oServlet, "req", "<BSMRequest></BSMRequest>").m_nStatus == HttpServletResponse.SC_BAD_REQUEST, "req: an empty BSM request returns 400");
		assertTrue(post(g_oServlet, "req", "<BSMRequest><id>00142a</id></BSMRequest>").m_nStatus == HttpServletResponse.SC_BAD_REQUEST, "req: a BSM request without a route returns 400");
		assertTrue(post(g_oServlet, "req", "<?xml version=\"1.0\"?><!DOCTYPE r [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>" + bsm("&x;", POINT)).m_nStatus == HttpServletResponse.SC_BAD_REQUEST, "req: a BSM request with a DOCTYPE returns 400");
		String sBig = bsm("00142a", POINT).replace("<route>", "<padding>" + new String(new char[70000]).replace('\0', ' ') + "</padding><route>");
		assertTrue(post(g_oServlet, "req", sBig).m_nStatus == HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE, "req: a body over 64 KiB returns 413");
		assertTrue(post(g_oServlet, "req", bsm("00142a", POINT)).m_nStatus == HttpServletResponse.SC_OK, "req: a valid BSM request whose route has one point returns 200");
	}


	@Test
	@Order(3)
	void saturation()
		throws Exception
	{
		Field oField = RSUServlet.class.getDeclaredField("bsmExecutor");
		oField.setAccessible(true);
		ThreadPoolExecutor oPool = (ThreadPoolExecutor)oField.get(g_oServlet); // bsmThreads 1, bsmQueue 1
		CountDownLatch oStarted = new CountDownLatch(1);
		CountDownLatch oRelease = new CountDownLatch(1);
		oPool.execute(() ->
		{
			oStarted.countDown();
			RequestUtilTest.awaitQuietly(oRelease);
		});
		oStarted.await(5, TimeUnit.SECONDS);
		oPool.execute(() -> {}); // fills the queue

		assertTrue(post(g_oServlet, "req", bsm("00142b", POINT + POINT)).m_nStatus == HttpServletResponse.SC_SERVICE_UNAVAILABLE, "req: with the BSM thread busy and the queue full, a request returns 503");
		oRelease.countDown();
		assertTrue(RequestUtilTest.waitIdle(oPool, 5000), "req: the BSM queue empties once the thread is free");
		assertTrue(post(g_oServlet, "req", bsm("00142c", POINT + POINT)).m_nStatus == HttpServletResponse.SC_OK, "req: BSM requests are accepted again after the queue empties");
		RequestUtilTest.waitIdle(oPool, 10000);
	}


	/**
	 * BSM tasks keep the RSU list they were given. A registration must not
	 * change that list while they iterate over it.
	 */
	@Test
	@Order(4)
	void listSnapshot()
		throws Exception
	{
		ArrayList<RSUBoundingbox> oTaskList = rsuList(g_oServlet);
		ArrayList<RSUBoundingbox> oCopy = new ArrayList(oTaskList);
		boolean bBroken = false;
		try
		{
			for (RSUBoundingbox oRsu : oTaskList)
				post(g_oServlet, "register", rsu("rsu-" + oRsu.getCenterLoc().v2xhub_port, Integer.toString(45000 + oCopy.indexOf(oRsu))));
		}
		catch (java.util.ConcurrentModificationException oEx)
		{
			bBroken = true;
		}
		assertTrue(!bBroken, "register: registering while a BSM task iterates over the RSU list does not break the iteration");
		assertTrue(oTaskList.equals(oCopy), "register: the RSU list a BSM task holds is not changed");
		assertTrue(rsuList(g_oServlet) != oTaskList && rsuList(g_oServlet).size() > oCopy.size(), "register: the new registrations are in the current list");
	}
}
