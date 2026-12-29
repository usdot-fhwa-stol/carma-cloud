package cc.test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Proxy;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPInputStream;
import javax.servlet.ReadListener;
import javax.servlet.ServletConfig;
import javax.servlet.ServletContext;
import javax.servlet.ServletInputStream;
import javax.servlet.http.HttpServletRequest;


/**
 * Helpers for tests of servlets that read a request body and send HTTP
 * requests of their own: mock requests with a body, a mock servlet
 * configuration, and a local HTTP receiver.
 */
public final class Http
{
	private Http()
	{
	}


	/**
	 * Creates a mock POST request with a body.
	 *
	 * @param sUri request URI
	 * @param sBody the body, sent as UTF-8
	 * @param bDeclareLength true to give the length in Content-Length, false
	 * to leave it unknown as for a chunked request
	 */
	public static HttpServletRequest post(String sUri, String sBody, boolean bDeclareLength)
	{
		byte[] yBody = sBody.getBytes(StandardCharsets.UTF_8);
		ByteArrayInputStream oBody = new ByteArrayInputStream(yBody);
		ServletInputStream oIn = new ServletInputStream()
		{
			@Override
			public int read()
			{
				return oBody.read();
			}


			@Override
			public int read(byte[] yBuf, int nOff, int nLen)
			{
				return oBody.read(yBuf, nOff, nLen);
			}


			@Override
			public boolean isFinished()
			{
				return oBody.available() == 0;
			}


			@Override
			public boolean isReady()
			{
				return true;
			}


			@Override
			public void setReadListener(ReadListener oListener)
			{
			}
		};
		HttpServletRequest oOther = TestUtil.request(sUri); // answers everything else
		return (HttpServletRequest)Proxy.newProxyInstance(Http.class.getClassLoader(), new Class[]{HttpServletRequest.class}, (oProxy, oMethod, oArgs) ->
		{
			switch (oMethod.getName())
			{
				case "getRemoteAddr": return "127.0.0.1";
				case "getInputStream": return oIn;
				case "getContentLengthLong": return bDeclareLength ? (long)yBody.length : -1L;
				case "getContentLength": return bDeclareLength ? yBody.length : -1;
				default: return oMethod.invoke(oOther, oArgs);
			}
		});
	}


	/**
	 * Creates a mock servlet configuration whose context keeps attributes.
	 *
	 * @param sParams init parameter names and values, alternating
	 */
	public static ServletConfig config(String... sParams)
	{
		Map<String, String> oParams = new HashMap();
		for (int nIndex = 0; nIndex < sParams.length; nIndex += 2)
			oParams.put(sParams[nIndex], sParams[nIndex + 1]);
		Map<String, Object> oAttributes = new ConcurrentHashMap();
		ServletContext oContext = (ServletContext)Proxy.newProxyInstance(Http.class.getClassLoader(), new Class[]{ServletContext.class}, (oProxy, oMethod, oArgs) ->
		{
			switch (oMethod.getName())
			{
				case "getAttribute": return oAttributes.get((String)oArgs[0]);
				case "setAttribute": oAttributes.put((String)oArgs[0], oArgs[1]); return null;
				case "removeAttribute": oAttributes.remove((String)oArgs[0]); return null;
				case "getInitParameter": return null;
				case "log": return null;
				default: return null;
			}
		});
		return (ServletConfig)Proxy.newProxyInstance(Http.class.getClassLoader(), new Class[]{ServletConfig.class}, (oProxy, oMethod, oArgs) ->
		{
			switch (oMethod.getName())
			{
				case "getInitParameter": return oParams.get((String)oArgs[0]);
				case "getInitParameterNames": return Collections.enumeration(oParams.keySet());
				case "getServletContext": return oContext;
				case "getServletName": return "test";
				default: return null;
			}
		});
	}


	/**
	 * A request received by a Receiver.
	 */
	public static class Received
	{
		public final String m_sRequestLine;
		public final Map<String, String> m_oHeaders;
		public final byte[] m_yBody;


		Received(String sRequestLine, Map<String, String> oHeaders, byte[] yBody)
		{
			m_sRequestLine = sRequestLine;
			m_oHeaders = oHeaders;
			m_yBody = yBody;
		}


		/**
		 * @return the body as text, unzipped if it was sent with gzip
		 */
		public String text()
			throws IOException
		{
			if (!"gzip".equals(m_oHeaders.get("content-encoding")))
				return new String(m_yBody, StandardCharsets.UTF_8);
			try (InputStream oIn = new GZIPInputStream(new ByteArrayInputStream(m_yBody)))
			{
				return new String(readAll(oIn), StandardCharsets.UTF_8);
			}
		}
	}


	/**
	 * A local HTTP server that records each request and answers 200.
	 */
	public static class Receiver implements AutoCloseable
	{
		private final ServerSocket m_oServer;
		private final LinkedBlockingQueue<Received> m_oReceived = new LinkedBlockingQueue();


		public Receiver()
			throws IOException
		{
			m_oServer = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
			Thread oThread = new Thread(this::serve, "test-receiver");
			oThread.setDaemon(true);
			oThread.start();
		}


		public int port()
		{
			return m_oServer.getLocalPort();
		}


		/**
		 * Waits for the next request.
		 *
		 * @return the request, or null if none arrived in time
		 */
		public Received next(long lTimeoutMs)
			throws InterruptedException
		{
			return m_oReceived.poll(lTimeoutMs, TimeUnit.MILLISECONDS);
		}


		/**
		 * @return the requests received so far that next has not returned
		 */
		public List<Received> drain()
		{
			ArrayList<Received> oList = new ArrayList();
			m_oReceived.drainTo(oList);
			return oList;
		}


		private void serve()
		{
			while (!m_oServer.isClosed())
			{
				try (Socket oSocket = m_oServer.accept())
				{
					InputStream oIn = oSocket.getInputStream();
					String sRequestLine = readLine(oIn);
					Map<String, String> oHeaders = new HashMap();
					String sLine;
					while (!(sLine = readLine(oIn)).isEmpty())
					{
						int nColon = sLine.indexOf(':');
						if (nColon > 0)
							oHeaders.put(sLine.substring(0, nColon).trim().toLowerCase(), sLine.substring(nColon + 1).trim());
					}
					int nLength = Integer.parseInt(oHeaders.getOrDefault("content-length", "0"));
					byte[] yBody = new byte[nLength];
					int nTotal = 0;
					int nRead;
					while (nTotal < nLength && (nRead = oIn.read(yBody, nTotal, nLength - nTotal)) >= 0)
						nTotal += nRead;
					m_oReceived.add(new Received(sRequestLine, oHeaders, yBody));
					OutputStream oOut = oSocket.getOutputStream();
					oOut.write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
					oOut.flush();
				}
				catch (IOException | RuntimeException oEx)
				{
					// the server was closed, or a client went away
				}
			}
		}


		@Override
		public void close()
			throws IOException
		{
			m_oServer.close();
		}
	}


	private static String readLine(InputStream oIn)
		throws IOException
	{
		StringBuilder sLine = new StringBuilder();
		int nByte;
		while ((nByte = oIn.read()) >= 0 && nByte != '\n')
		{
			if (nByte != '\r')
				sLine.append((char)nByte);
		}
		return sLine.toString();
	}


	public static byte[] readAll(InputStream oIn)
		throws IOException
	{
		ByteArrayOutputStream oBuf = new ByteArrayOutputStream();
		byte[] yBuf = new byte[8192];
		int nRead;
		while ((nRead = oIn.read(yBuf)) >= 0)
			oBuf.write(yBuf, 0, nRead);
		return oBuf.toByteArray();
	}
}
