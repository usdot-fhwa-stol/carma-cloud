package cc.test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Stream;
import javax.servlet.ServletOutputStream;
import javax.servlet.WriteListener;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;


/**
 * Helpers for the JUnit regression tests: unit conversions, mock servlet
 * requests and responses, temporary folders and symbolic links.
 */
public final class TestUtil
{
	private static boolean g_bUnits = false;


	private TestUtil()
	{
	}


	/**
	 * Loads the unit conversions that traffic controls need, once. The file
	 * is osmbin/units.csv, or the cc.test.units system property, which
	 * scripts/run_tests.sh sets.
	 */
	public static synchronized void initUnits()
	{
		if (!g_bUnits)
		{
			cc.util.Units.getInstance().init(System.getProperty("cc.test.units", "osmbin/units.csv"));
			g_bUnits = true;
		}
	}


	/**
	 * Stops a test that cannot run on this machine. On Windows the test is
	 * reported as skipped. On Linux, where the tests run in CI, it fails, so
	 * a check that did not run cannot be missed.
	 *
	 * @param sReason why the test cannot run
	 */
	public static void skip(String sReason)
	{
		if (System.getProperty("os.name").startsWith("Windows"))
			Assumptions.abort(sReason);
		Assertions.fail("could not run: " + sReason);
	}


	/**
	 * Creates a symbolic link, or returns false if this system does not allow
	 * it, for example Windows without developer mode.
	 */
	public static boolean symlink(Path oLink, Path oTarget)
		throws IOException
	{
		try
		{
			Files.createDirectories(oLink.getParent());
			Files.createSymbolicLink(oLink, oTarget);
			return true;
		}
		catch (UnsupportedOperationException | FileSystemException oEx)
		{
			return false;
		}
	}


	public static Path write(Path oFile, String sContents)
		throws IOException
	{
		Files.createDirectories(oFile.getParent());
		return Files.write(oFile, sContents.getBytes(StandardCharsets.UTF_8));
	}


	public static Path tempDir(String sPrefix)
		throws IOException
	{
		return Files.createTempDirectory(sPrefix).toRealPath();
	}


	public static void deleteTree(Path oDir)
	{
		try (Stream<Path> oPaths = Files.walk(oDir))
		{
			oPaths.sorted(Comparator.reverseOrder()).forEach(oPath ->
			{
				try
				{
					Files.deleteIfExists(oPath);
				}
				catch (IOException oEx)
				{
				}
			});
		}
		catch (IOException oEx)
		{
		}
	}


	/**
	 * Creates a mock request.
	 *
	 * @param sUri request URI
	 * @param sParams parameter names and values, alternating; a null value
	 * leaves the parameter out
	 */
	public static HttpServletRequest request(String sUri, String... sParams)
	{
		Map<String, String> oParams = new HashMap();
		for (int nIndex = 0; nIndex < sParams.length; nIndex += 2)
		{
			if (sParams[nIndex + 1] != null)
				oParams.put(sParams[nIndex], sParams[nIndex + 1]);
		}
		return (HttpServletRequest)Proxy.newProxyInstance(TestUtil.class.getClassLoader(), new Class[]{HttpServletRequest.class}, (oProxy, oMethod, oArgs) ->
		{
			switch (oMethod.getName())
			{
				case "getParameter": return oParams.get((String)oArgs[0]);
				case "getParameterValues": return oParams.containsKey((String)oArgs[0]) ? new String[]{oParams.get((String)oArgs[0])} : null;
				case "getRequestURI": return sUri;
				default: return defaultValue(oMethod);
			}
		});
	}


	/**
	 * Mock response that records the status code and the body.
	 */
	public static class Response
	{
		public int m_nStatus = HttpServletResponse.SC_OK;
		public final ByteArrayOutputStream m_oBody = new ByteArrayOutputStream();


		public String body()
		{
			return new String(m_oBody.toByteArray(), StandardCharsets.UTF_8);
		}


		public HttpServletResponse proxy()
		{
			return (HttpServletResponse)Proxy.newProxyInstance(TestUtil.class.getClassLoader(), new Class[]{HttpServletResponse.class}, (oProxy, oMethod, oArgs) ->
			{
				switch (oMethod.getName())
				{
					case "sendError":
					case "setStatus": m_nStatus = (Integer)oArgs[0]; return null;
					case "getWriter": return new PrintWriter(new OutputStreamWriter(m_oBody, StandardCharsets.UTF_8));
					case "getOutputStream": return new ServletOutputStream()
					{
						@Override
						public void write(int nByte)
						{
							m_oBody.write(nByte);
						}


						@Override
						public boolean isReady()
						{
							return true;
						}


						@Override
						public void setWriteListener(WriteListener oListener)
						{
						}
					};
					default: return defaultValue(oMethod);
				}
			});
		}
	}


	/**
	 * Runs code and returns what it printed to standard error, so expected
	 * stack traces do not clutter the output and can be checked.
	 */
	public static String captureErr(ThrowingRunnable oRun)
		throws Exception
	{
		PrintStream oErr = System.err;
		ByteArrayOutputStream oBuf = new ByteArrayOutputStream();
		System.setErr(new PrintStream(oBuf, true, "UTF-8"));
		try
		{
			oRun.run();
		}
		finally
		{
			System.setErr(oErr);
		}
		return new String(oBuf.toByteArray(), StandardCharsets.UTF_8);
	}


	public interface ThrowingRunnable
	{
		void run() throws Exception;
	}


	private static Object defaultValue(Method oMethod)
	{
		Class<?> oType = oMethod.getReturnType();
		if (oType == boolean.class)
			return false;
		if (oType == int.class)
			return 0;
		if (oType == long.class)
			return 0L;
		return null;
	}
}
