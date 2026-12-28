package cc.test;


/**
 * Runs the regression tests and exits with status 1 if any check fails.
 * scripts/run_tests.sh compiles and runs them.
 *
 * Usage: java cc.test.RunTests <path to units.csv>
 */
public final class RunTests
{
	private RunTests()
	{
	}


	public static void main(String[] sArgs)
		throws Exception
	{
		if (sArgs.length < 1)
		{
			System.err.println("Usage: java cc.test.RunTests <path to units.csv>");
			System.exit(2);
		}
		cc.util.Units.getInstance().init(sArgs[0]);

		run("FileUtil.resolveUnder", cc.util.FileUtilTest::run);
		run("TrafCtrl ids", cc.ctrl.TrafCtrlIdTest::run);
		run("WxPoly", cc.ws.WxPolyTest::run);
		run("IHP.getFile", cc.ihp.IHPGetFileTest::run);
		run("CtrlTiles", cc.ws.CtrlTilesTest::run);
		run("GeoLanes", cc.ws.GeoLanesTest::run);

		System.out.println();
		System.out.println(String.format("%d passed, %d failed, %d skipped", Check.g_nPass, Check.g_nFail, Check.g_nSkip));
		for (String sFailure : Check.FAILURES)
			System.out.println("FAILED: " + sFailure);
		System.exit(Check.g_nFail == 0 ? 0 : 1);
	}


	private static void run(String sName, Check.ThrowingRunnable oTest)
	{
		System.out.println(sName);
		try
		{
			oTest.run();
		}
		catch (Throwable oEx)
		{
			oEx.printStackTrace();
			Check.that(sName + " ran without an unexpected exception", false);
		}
	}
}
