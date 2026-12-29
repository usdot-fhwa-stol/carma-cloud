package cc.ws;

import cc.ctrl.CtrlLineArcs;
import cc.ctrl.TrafCtrl;
import cc.ctrl.proc.ProcCtrl;
import cc.geosrv.Mercator;
import cc.geosrv.xodr.XodrUtil;
import cc.test.TestUtil;
import cc.util.Arrays;
import java.io.DataOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.stream.Stream;
import javax.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import static org.junit.jupiter.api.Assertions.assertTrue;


/**
 * Tests the CtrlTiles endpoints that build file paths from request
 * parameters: add, saveEdit and delete with the id, and split with clafile.
 * Checks that none of them can reach a file outside its folder. Requests go
 * through doPost with a logged in session.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public final class CtrlTilesTest
{
	private static final String ID = "/fe2d51d4/1ee221e4/11622958/2c49f584";
	private static final String[] BAD_IDS = new String[]
	{
		"/../../../../etc/passwd", "/fe2d51d4/../11622958/2c49f584", ID.toUpperCase(), ID + "/x", ID.substring(1), "", null
	};


	private static Path g_oTmp;
	private static String g_sToken;


	@BeforeAll
	static void setUp()
		throws Exception
	{
		TestUtil.initUnits();
		g_oTmp = TestUtil.tempDir("ctrltilestest");
		CtrlTiles.g_sCtrlDir = g_oTmp.resolve("traf_ctrls").toString(); // configured without a trailing slash
		CtrlTiles.g_sLineArcDir = g_oTmp.resolve("linearcs").toString() + "/";
		CtrlTiles.g_sTdFileFormat = g_oTmp.resolve("td").toString() + "/%d/ctrls_%d_%d_%d.bin";
		CtrlTiles.g_nZoom = 16;
		ProcCtrl.setStaticVariables(0.5, CtrlTiles.g_sCtrlDir, CtrlTiles.g_sTdFileFormat, CtrlTiles.g_nZoom);
		new TimeSource(false); // normally created when the servlets start
		g_sToken = SessMgr.getSession(TestUtil.request("/api/auth/login"), true).m_sToken;
	}


	@AfterAll
	static void tearDown()
	{
		if (g_oTmp != null)
			TestUtil.deleteTree(g_oTmp);
	}


	@Test
	@Order(1)
	void idEndpoints()
		throws Exception
	{
		Path oOutside = TestUtil.write(g_oTmp.resolve("outside/1ee221e4/11622958/2c49f584.bin"), "not a control");
		boolean bLinked = TestUtil.symlink(g_oTmp.resolve("traf_ctrls/fe2d51d4"), oOutside.getParent().getParent().getParent());
		String sExpected = g_oTmp.resolve("traf_ctrls/fe2d51d4/1ee221e4/11622958/2c49f584.bin").toString();
		for (String sMethod : new String[]{"add", "saveEdit", "delete"})
		{
			TestUtil.Response oRes = post(sMethod, null, ID);
			assertTrue(oRes.m_nStatus == HttpServletResponse.SC_UNAUTHORIZED, sMethod + ": no token returns 401");

			for (String sId : BAD_IDS)
			{
				TestUtil.Response oBad = new TestUtil.Response();
				String sErr = TestUtil.captureErr(() -> post(sMethod, g_sToken, sId, oBad));
				assertTrue(oBad.m_nStatus == HttpServletResponse.SC_BAD_REQUEST && sErr.isEmpty(), sMethod + ": id=" + sId + " returns 400 before any file is opened");
			}

			if (bLinked)
			{
				TestUtil.Response oLinked = new TestUtil.Response();
				String sErr = TestUtil.captureErr(() -> post(sMethod, g_sToken, ID, oLinked));
				assertTrue(oLinked.m_nStatus == HttpServletResponse.SC_BAD_REQUEST && sErr.isEmpty(), sMethod + ": id whose folder is linked outside returns 400 before any file is opened");
			}
			else
				TestUtil.skip("this system cannot create symbolic links");
		}
		if (bLinked)
			Files.delete(g_oTmp.resolve("traf_ctrls/fe2d51d4"));

		// a valid id passes the checks and reads its file inside the control folder;
		// no control exists here, so reading fails and the endpoint answers 400 as before
		for (String sMethod : new String[]{"add", "saveEdit", "delete"})
		{
			TestUtil.Response oRes = new TestUtil.Response();
			String sErr = TestUtil.captureErr(() -> post(sMethod, g_sToken, ID, oRes));
			assertTrue(sErr.contains("NoSuchFileException: " + sExpected), sMethod + ": valid id opens " + sExpected);
		}
	}


	/**
	 * TrafCtrl.write writes a .bin and a .json file. Neither may be written
	 * when either would end up outside the control folder.
	 */
	@Test
	@Order(2)
	void controlWrites()
		throws Exception
	{
		ArrayList<Integer> nVtypes = new ArrayList();
		nVtypes.add(0);
		TrafCtrl oCtrl = new TrafCtrl("maxspeed", 25, nVtypes, 0, 0, lane().m_dLineArcs, "before", false, ProcCtrl.CC);
		oCtrl.write(ProcCtrl.g_sTrafCtrlDir, ProcCtrl.g_dExplodeStep, ProcCtrl.g_nDefaultZoom, ProcCtrl.CC);
		String sId = TrafCtrl.getId(oCtrl.m_yId);
		Path oBin = g_oTmp.resolve("traf_ctrls" + sId + ".bin");
		Path oJson = g_oTmp.resolve("traf_ctrls" + sId + ".bin.json"); // existing name, read by FilterControls
		assertTrue(Files.isRegularFile(oBin) && Files.isRegularFile(oJson), "write: creates the .bin and .bin.json files inside the control folder");

		Path oVictim = TestUtil.write(g_oTmp.resolve("outside/victim.json"), "untouched");
		Files.delete(oJson);
		if (!TestUtil.symlink(oJson, oVictim))
		{
			TestUtil.skip("this system cannot create symbolic links");
			return;
		}
		byte[] yBin = Files.readAllBytes(oBin);
		boolean bRefused;
		try
		{
			oCtrl.write(ProcCtrl.g_sTrafCtrlDir, ProcCtrl.g_dExplodeStep, ProcCtrl.g_nDefaultZoom, ProcCtrl.CC);
			bRefused = false;
		}
		catch (java.io.IOException oEx)
		{
			bRefused = true;
		}
		assertTrue(bRefused, "write: refused when the .bin.json file is a link outside");
		assertTrue("untouched".equals(new String(Files.readAllBytes(oVictim), "UTF-8")), "write: the file outside is not changed");
		assertTrue(java.util.Arrays.equals(yBin, Files.readAllBytes(oBin)), "write: the .bin file is not written either");

		// saveEdit with only a new label rewrites the same control files
		TestUtil.Response oRes = new TestUtil.Response();
		String sErr = TestUtil.captureErr(() -> new CtrlTiles().doPost(TestUtil.request("/api/ctrl/saveEdit", "token", g_sToken, "id", sId,
			"type", "12", "vtypes[]", "0", "value1", "25", "label", "after"), oRes.proxy()));
		assertTrue(oRes.m_nStatus == HttpServletResponse.SC_BAD_REQUEST && sErr.contains("Control file is outside"), "saveEdit: label-only edit with the .bin.json file linked outside returns 400");
		assertTrue("untouched".equals(new String(Files.readAllBytes(oVictim), "UTF-8")), "saveEdit: the file outside is not changed");
		assertTrue(java.util.Arrays.equals(yBin, Files.readAllBytes(oBin)), "saveEdit: the .bin file is not changed");

		// with the link removed, the same label-only edit succeeds
		Files.delete(oJson);
		Files.write(oJson, new byte[0]);
		TestUtil.Response oOk = new TestUtil.Response();
		TestUtil.captureErr(() -> new CtrlTiles().doPost(TestUtil.request("/api/ctrl/saveEdit", "token", g_sToken, "id", sId,
			"type", "12", "vtypes[]", "0", "value1", "25", "label", "after"), oOk.proxy()));
		assertTrue(oOk.m_nStatus == HttpServletResponse.SC_OK
			&& new String(Files.readAllBytes(oJson), "UTF-8").contains("after"), "saveEdit: label-only edit without links returns 200 and writes the label");
	}


	@Test
	@Order(3)
	void split()
		throws Exception
	{
		String sDir = CtrlTiles.g_sLineArcDir;
		Path oSecret = TestUtil.write(g_oTmp.resolve("outside/secret.bin"), "secret");
		for (String sCla : new String[]{"/etc/passwd", oSecret.toString(), sDir + "direction/../../outside/secret.bin", "../outside/secret.bin", sDir, "", null})
		{
			TestUtil.Response oRes = postSplit(g_sToken, sCla);
			assertTrue(oRes.m_nStatus == HttpServletResponse.SC_BAD_REQUEST, "split: clafile=" + sCla + " returns 400");
		}

		TestUtil.Response oRes = postSplit(g_sToken, sDir + "direction/missing.bin");
		assertTrue(oRes.m_nStatus == HttpServletResponse.SC_OK, "split: missing file inside the folder returns 200 and does nothing (as before)");

		// a valid line arc file with one lane, and its pavement file: both pass
		// the checks and the lane is split into new controls
		writeLane(g_oTmp.resolve("linearcs/direction/road.bin"));
		writeLane(g_oTmp.resolve("linearcs/pavement/road.bin.pvmt"));
		long lCtrlsBefore = countFiles(g_oTmp.resolve("traf_ctrls"));
		oRes = postSplit(g_sToken, sDir + "direction/road.bin");
		long lCtrlsAfter = countFiles(g_oTmp.resolve("traf_ctrls"));
		assertTrue(oRes.m_nStatus == HttpServletResponse.SC_OK && lCtrlsAfter > lCtrlsBefore, "split: valid files return 200 and create controls (" + (lCtrlsAfter - lCtrlsBefore) + " files)");

		// the configured line arc folder can itself be a link
		Path oLinkedDir = g_oTmp.resolve("linked-linearcs");
		if (TestUtil.symlink(oLinkedDir, g_oTmp.resolve("linearcs")))
		{
			CtrlTiles.g_sLineArcDir = oLinkedDir.toString() + "/";
			oRes = postSplit(g_sToken, CtrlTiles.g_sLineArcDir + "direction/road.bin");
			assertTrue(oRes.m_nStatus == HttpServletResponse.SC_OK, "split: valid files under a linked line arc folder return 200");
			oRes = postSplit(g_sToken, CtrlTiles.g_sLineArcDir + "direction/../../outside/secret.bin");
			assertTrue(oRes.m_nStatus == HttpServletResponse.SC_BAD_REQUEST, "split: traversal under a linked line arc folder returns 400");
			CtrlTiles.g_sLineArcDir = sDir;
		}
		else
			TestUtil.skip("this system cannot create symbolic links");

		if (!TestUtil.symlink(g_oTmp.resolve("linearcs/direction/link.bin"), oSecret))
		{
			TestUtil.skip("this system cannot create symbolic links");
			return;
		}
		oRes = postSplit(g_sToken, sDir + "direction/link.bin");
		assertTrue(oRes.m_nStatus == HttpServletResponse.SC_BAD_REQUEST, "split: clafile linked to a file outside returns 400");

		TestUtil.deleteTree(g_oTmp.resolve("linearcs/pavement"));
		TestUtil.symlink(g_oTmp.resolve("linearcs/pavement"), g_oTmp.resolve("outside"));
		oRes = postSplit(g_sToken, sDir + "direction/road.bin");
		assertTrue(oRes.m_nStatus == HttpServletResponse.SC_BAD_REQUEST, "split: pavement folder linked outside returns 400");
	}


	/**
	 * Creates one straight 100 m driving lane.
	 */
	private static CtrlLineArcs lane()
	{
		double dX = Mercator.lonToMeters(-77.15);
		double dY = Mercator.latToMeters(38.95);
		double[] dCenter = Arrays.newDoubleArray();
		dCenter = Arrays.add(dCenter, new double[]{Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE});
		for (int nStep = 0; nStep <= 10; nStep++)
		{
			dCenter = Arrays.addAndUpdate(dCenter, dX + nStep * 10.0, dY);
			dCenter = Arrays.add(dCenter, 3.6);
		}
		return new CtrlLineArcs(1, 0, -1, -1, XodrUtil.getLaneType("driving"), dCenter, 0.1);
	}


	/**
	 * Writes a line arc file with one straight 100 m driving lane.
	 */
	private static void writeLane(Path oFile)
		throws Exception
	{
		Files.createDirectories(oFile.getParent());
		try (DataOutputStream oOut = new DataOutputStream(Files.newOutputStream(oFile)))
		{
			lane().write(oOut);
		}
	}


	private static long countFiles(Path oDir)
		throws Exception
	{
		if (!Files.exists(oDir))
			return 0;
		try (Stream<Path> oPaths = Files.walk(oDir))
		{
			return oPaths.filter(Files::isRegularFile).count();
		}
	}


	private static TestUtil.Response post(String sMethod, String sToken, String sId)
		throws Exception
	{
		TestUtil.Response oRes = new TestUtil.Response();
		post(sMethod, sToken, sId, oRes);
		return oRes;
	}


	private static void post(String sMethod, String sToken, String sId, TestUtil.Response oRes)
		throws Exception
	{
		new CtrlTiles().doPost(TestUtil.request("/api/ctrl/" + sMethod, "token", sToken, "id", sId,
			"type", "12", "vtypes[]", "0", "value", "30", "s", "0", "e", "1"), oRes.proxy());
	}


	private static TestUtil.Response postSplit(String sToken, String sLineArcFile)
		throws Exception
	{
		TestUtil.Response oRes = new TestUtil.Response();
		new CtrlTiles().doPost(TestUtil.request("/api/ctrl/split", "token", sToken, "clafile", sLineArcFile), oRes.proxy());
		return oRes;
	}
}
