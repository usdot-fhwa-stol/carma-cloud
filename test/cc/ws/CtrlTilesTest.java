package cc.ws;

import cc.ctrl.CtrlLineArcs;
import cc.ctrl.proc.ProcCtrl;
import cc.geosrv.Mercator;
import cc.geosrv.xodr.XodrUtil;
import cc.test.Check;
import cc.util.Arrays;
import java.io.DataOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import javax.servlet.http.HttpServletResponse;


/**
 * Tests the CtrlTiles endpoints that build file paths from request
 * parameters: add, saveEdit and delete with the id, and split with clafile
 * (OMDO-199, CISA F-05). Requests go through doPost with a logged in session.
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
	 * Writes a line arc file with one straight 100 m driving lane.
	 */
	private static void writeLane(Path oFile)
		throws Exception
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
		CtrlLineArcs oLane = new CtrlLineArcs(1, 0, -1, -1, XodrUtil.getLaneType("driving"), dCenter, 0.1);
		Files.createDirectories(oFile.getParent());
		try (DataOutputStream oOut = new DataOutputStream(Files.newOutputStream(oFile)))
		{
			oLane.write(oOut);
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
