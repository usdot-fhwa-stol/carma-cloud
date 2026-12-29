package cc.ws;

import cc.ctrl.CtrlLineArcs;
import cc.ctrl.TrafCtrl;
import cc.ctrl.proc.ProcCtrl;
import cc.geosrv.Mercator;
import cc.geosrv.xodr.XodrUtil;
import cc.test.Check;
import cc.util.Arrays;
import java.io.DataOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.stream.Stream;
import javax.servlet.http.HttpServletResponse;


/**
 * Tests the CtrlTiles endpoints that build file paths from request
 * parameters: add, saveEdit and delete with the id, and split with clafile.
 * Checks that none of them can reach a file outside its folder. Requests go
 * through doPost with a logged in session.
 */
public final class CtrlTilesTest
{
	private static final String ID = "/fe2d51d4/1ee221e4/11622958/2c49f584";
	private static final String[] BAD_IDS = new String[]
	{
		"/../../../../etc/passwd", "/fe2d51d4/../11622958/2c49f584", ID.toUpperCase(), ID + "/x", ID.substring(1), "", null
	};


	private CtrlTilesTest()
	{
	}


	public static void run()
		throws Exception
	{
		Path oTmp = Check.tempDir("ctrltilestest");
		try
		{
			CtrlTiles.g_sCtrlDir = oTmp.resolve("traf_ctrls").toString(); // configured without a trailing slash
			CtrlTiles.g_sLineArcDir = oTmp.resolve("linearcs").toString() + "/";
			CtrlTiles.g_sTdFileFormat = oTmp.resolve("td").toString() + "/%d/ctrls_%d_%d_%d.bin";
			CtrlTiles.g_nZoom = 16;
			ProcCtrl.setStaticVariables(0.5, CtrlTiles.g_sCtrlDir, CtrlTiles.g_sTdFileFormat, CtrlTiles.g_nZoom);
			new TimeSource(false); // normally created when the servlets start
			String sToken = SessMgr.getSession(Check.request("/api/auth/login"), true).m_sToken;

			idEndpoints(oTmp, sToken);
			controlWrites(oTmp, sToken);
			split(oTmp, sToken);
		}
		finally
		{
			Check.deleteTree(oTmp);
		}
	}


	private static void idEndpoints(Path oTmp, String sToken)
		throws Exception
	{
		Path oOutside = Check.write(oTmp.resolve("outside/1ee221e4/11622958/2c49f584.bin"), "not a control");
		boolean bLinked = Check.symlink(oTmp.resolve("traf_ctrls/fe2d51d4"), oOutside.getParent().getParent().getParent());
		String sExpected = oTmp.resolve("traf_ctrls/fe2d51d4/1ee221e4/11622958/2c49f584.bin").toString();
		for (String sMethod : new String[]{"add", "saveEdit", "delete"})
		{
			Check.Response oRes = post(sMethod, null, ID);
			Check.that(sMethod + ": no token returns 401", oRes.m_nStatus == HttpServletResponse.SC_UNAUTHORIZED);

			for (String sId : BAD_IDS)
			{
				Check.Response oBad = new Check.Response();
				String sErr = Check.captureErr(() -> post(sMethod, sToken, sId, oBad));
				Check.that(sMethod + ": id=" + sId + " returns 400 before any file is opened", oBad.m_nStatus == HttpServletResponse.SC_BAD_REQUEST && sErr.isEmpty());
			}

			if (bLinked)
			{
				Check.Response oLinked = new Check.Response();
				String sErr = Check.captureErr(() -> post(sMethod, sToken, ID, oLinked));
				Check.that(sMethod + ": id whose folder is linked outside returns 400 before any file is opened", oLinked.m_nStatus == HttpServletResponse.SC_BAD_REQUEST && sErr.isEmpty());
			}
			else
				Check.skip(sMethod + ": id whose folder is linked outside returns 400", "this system cannot create symbolic links");
		}
		if (bLinked)
			Files.delete(oTmp.resolve("traf_ctrls/fe2d51d4"));

		// a valid id passes the checks and reads its file inside the control folder;
		// no control exists here, so reading fails and the endpoint answers 400 as before
		for (String sMethod : new String[]{"add", "saveEdit", "delete"})
		{
			Check.Response oRes = new Check.Response();
			String sErr = Check.captureErr(() -> post(sMethod, sToken, ID, oRes));
			Check.that(sMethod + ": valid id opens " + sExpected, sErr.contains("NoSuchFileException: " + sExpected));
		}
	}


	/**
	 * TrafCtrl.write writes a .bin and a .json file. Neither may be written
	 * when either would end up outside the control folder.
	 */
	private static void controlWrites(Path oTmp, String sToken)
		throws Exception
	{
		ArrayList<Integer> nVtypes = new ArrayList();
		nVtypes.add(0);
		TrafCtrl oCtrl = new TrafCtrl("maxspeed", 25, nVtypes, 0, 0, lane().m_dLineArcs, "before", false, ProcCtrl.CC);
		oCtrl.write(ProcCtrl.g_sTrafCtrlDir, ProcCtrl.g_dExplodeStep, ProcCtrl.g_nDefaultZoom, ProcCtrl.CC);
		String sId = TrafCtrl.getId(oCtrl.m_yId);
		Path oBin = oTmp.resolve("traf_ctrls" + sId + ".bin");
		Path oJson = oTmp.resolve("traf_ctrls" + sId + ".bin.json"); // existing name, read by FilterControls
		Check.that("write: creates the .bin and .bin.json files inside the control folder", Files.isRegularFile(oBin) && Files.isRegularFile(oJson));

		Path oVictim = Check.write(oTmp.resolve("outside/victim.json"), "untouched");
		Files.delete(oJson);
		if (!Check.symlink(oJson, oVictim))
		{
			Check.skip("write: linked output files", "this system cannot create symbolic links");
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
		Check.that("write: refused when the .bin.json file is a link outside", bRefused);
		Check.that("write: the file outside is not changed", "untouched".equals(new String(Files.readAllBytes(oVictim), "UTF-8")));
		Check.that("write: the .bin file is not written either", java.util.Arrays.equals(yBin, Files.readAllBytes(oBin)));

		// saveEdit with only a new label rewrites the same control files
		Check.Response oRes = new Check.Response();
		String sErr = Check.captureErr(() -> new CtrlTiles().doPost(Check.request("/api/ctrl/saveEdit", "token", sToken, "id", sId,
			"type", "12", "vtypes[]", "0", "value1", "25", "label", "after"), oRes.proxy()));
		Check.that("saveEdit: label-only edit with the .bin.json file linked outside returns 400", oRes.m_nStatus == HttpServletResponse.SC_BAD_REQUEST && sErr.contains("Control file is outside"));
		Check.that("saveEdit: the file outside is not changed", "untouched".equals(new String(Files.readAllBytes(oVictim), "UTF-8")));
		Check.that("saveEdit: the .bin file is not changed", java.util.Arrays.equals(yBin, Files.readAllBytes(oBin)));

		// with the link removed, the same label-only edit succeeds
		Files.delete(oJson);
		Files.write(oJson, new byte[0]);
		Check.Response oOk = new Check.Response();
		Check.captureErr(() -> new CtrlTiles().doPost(Check.request("/api/ctrl/saveEdit", "token", sToken, "id", sId,
			"type", "12", "vtypes[]", "0", "value1", "25", "label", "after"), oOk.proxy()));
		Check.that("saveEdit: label-only edit without links returns 200 and writes the label", oOk.m_nStatus == HttpServletResponse.SC_OK
			&& new String(Files.readAllBytes(oJson), "UTF-8").contains("after"));
	}


	private static void split(Path oTmp, String sToken)
		throws Exception
	{
		String sDir = CtrlTiles.g_sLineArcDir;
		Path oSecret = Check.write(oTmp.resolve("outside/secret.bin"), "secret");
		for (String sCla : new String[]{"/etc/passwd", oSecret.toString(), sDir + "direction/../../outside/secret.bin", "../outside/secret.bin", sDir, "", null})
		{
			Check.Response oRes = postSplit(sToken, sCla);
			Check.that("split: clafile=" + sCla + " returns 400", oRes.m_nStatus == HttpServletResponse.SC_BAD_REQUEST);
		}

		Check.Response oRes = postSplit(sToken, sDir + "direction/missing.bin");
		Check.that("split: missing file inside the folder returns 200 and does nothing (as before)", oRes.m_nStatus == HttpServletResponse.SC_OK);

		// a valid line arc file with one lane, and its pavement file: both pass
		// the checks and the lane is split into new controls
		writeLane(oTmp.resolve("linearcs/direction/road.bin"));
		writeLane(oTmp.resolve("linearcs/pavement/road.bin.pvmt"));
		long lCtrlsBefore = countFiles(oTmp.resolve("traf_ctrls"));
		oRes = postSplit(sToken, sDir + "direction/road.bin");
		long lCtrlsAfter = countFiles(oTmp.resolve("traf_ctrls"));
		Check.that("split: valid files return 200 and create controls (" + (lCtrlsAfter - lCtrlsBefore) + " files)",
			oRes.m_nStatus == HttpServletResponse.SC_OK && lCtrlsAfter > lCtrlsBefore);

		// the configured line arc folder can itself be a link
		Path oLinkedDir = oTmp.resolve("linked-linearcs");
		if (Check.symlink(oLinkedDir, oTmp.resolve("linearcs")))
		{
			CtrlTiles.g_sLineArcDir = oLinkedDir.toString() + "/";
			oRes = postSplit(sToken, CtrlTiles.g_sLineArcDir + "direction/road.bin");
			Check.that("split: valid files under a linked line arc folder return 200", oRes.m_nStatus == HttpServletResponse.SC_OK);
			oRes = postSplit(sToken, CtrlTiles.g_sLineArcDir + "direction/../../outside/secret.bin");
			Check.that("split: traversal under a linked line arc folder returns 400", oRes.m_nStatus == HttpServletResponse.SC_BAD_REQUEST);
			CtrlTiles.g_sLineArcDir = sDir;
		}
		else
			Check.skip("split: linked line arc folder", "this system cannot create symbolic links");

		if (!Check.symlink(oTmp.resolve("linearcs/direction/link.bin"), oSecret))
		{
			Check.skip("split: linked files", "this system cannot create symbolic links");
			return;
		}
		oRes = postSplit(sToken, sDir + "direction/link.bin");
		Check.that("split: clafile linked to a file outside returns 400", oRes.m_nStatus == HttpServletResponse.SC_BAD_REQUEST);

		Check.deleteTree(oTmp.resolve("linearcs/pavement"));
		Check.symlink(oTmp.resolve("linearcs/pavement"), oTmp.resolve("outside"));
		oRes = postSplit(sToken, sDir + "direction/road.bin");
		Check.that("split: pavement folder linked outside returns 400", oRes.m_nStatus == HttpServletResponse.SC_BAD_REQUEST);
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


	private static Check.Response post(String sMethod, String sToken, String sId)
		throws Exception
	{
		Check.Response oRes = new Check.Response();
		post(sMethod, sToken, sId, oRes);
		return oRes;
	}


	private static void post(String sMethod, String sToken, String sId, Check.Response oRes)
		throws Exception
	{
		new CtrlTiles().doPost(Check.request("/api/ctrl/" + sMethod, "token", sToken, "id", sId,
			"type", "12", "vtypes[]", "0", "value", "30", "s", "0", "e", "1"), oRes.proxy());
	}


	private static Check.Response postSplit(String sToken, String sLineArcFile)
		throws Exception
	{
		Check.Response oRes = new Check.Response();
		new CtrlTiles().doPost(Check.request("/api/ctrl/split", "token", sToken, "clafile", sLineArcFile), oRes.proxy());
		return oRes;
	}
}
