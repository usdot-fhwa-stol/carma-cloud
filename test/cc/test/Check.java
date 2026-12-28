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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Stream;
import javax.servlet.ServletOutputStream;
import javax.servlet.WriteListener;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;


/**
 * Small helpers for the regression tests: result counting, mock servlet
 * requests and responses, temporary folders and symbolic links. The tests use
 * no test framework so they build with the same jars as the application.
 */
public final class Check
{
	static int g_nPass = 0;
	static int g_nFail = 0;
	static int g_nSkip = 0;
	static final ArrayList<String> FAILURES = new ArrayList();


	private Check()
	{
	}


	/**
	 * Records one check.
	 *
	 * @param sName what is checked
	 * @param bOk true if the check passed
	 */
	public static void that(String sName, boolean bOk)
	{
		System.out.println((bOk ? "  PASS " : "  FAIL ") + sName);
		if (bOk)
			++g_nPass;
		else
		{
			++g_nFail;
			FAILURES.add(sName);
		}
	}


	/**
	 * Records a check that could not run on this machine. On Linux, where the
	 * tests run in CI, a skipped check counts as a failure so it cannot be
	 * missed.
	 */
	public static void skip(String sName, String sReason)
	{
		if (!System.getProperty("os.name").startsWith("Windows"))
		{
			that(sName + " (could not run: " + sReason + ")", false);
			return;
		}
		System.out.println("  SKIP " + sName + " (" + sReason + ")");
		++g_nSkip;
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
		return (HttpServletRequest)Proxy.newProxyInstance(Check.class.getClassLoader(), new Class[]{HttpServletRequest.class}, (oProxy, oMethod, oArgs) ->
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
			return (HttpServletResponse)Proxy.newProxyInstance(Check.class.getClassLoader(), new Class[]{HttpServletResponse.class}, (oProxy, oMethod, oArgs) ->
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
