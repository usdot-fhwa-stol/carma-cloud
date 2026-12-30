package cc.util;

import cc.test.Http;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;


/**
 * Tests that outbound requests finish within their deadline, so a receiver
 * that stops reading cannot hold a pool thread.
 */
public final class HttpPostTest
{
	@Test
	void delivers()
		throws Exception
	{
		try (Http.Receiver oReceiver = new Http.Receiver())
		{
			HttpPost.send("http://127.0.0.1:" + oReceiver.port() + "/bsmforward", "00142a".getBytes(StandardCharsets.US_ASCII), null, 1000, 5000);
			Http.Received oReq = oReceiver.next(5000);
			assertTrue(oReq != null && oReq.m_sRequestLine.startsWith("POST /bsmforward ")
				&& "application/x-www-form-urlencoded".equals(oReq.m_oHeaders.get("content-type")) && "00142a".equals(oReq.text()), "send: the receiver gets the body as a form POST");
		}
	}


	@Test
	void stalledReceiver()
		throws Exception
	{
		try (ServerSocket oServer = new ServerSocket())
		{
			oServer.setReceiveBufferSize(4096);
			oServer.bind(new java.net.InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 1);
			CompletableFuture<Socket> oAccepted = CompletableFuture.supplyAsync(() ->
			{
				try
				{
					return oServer.accept(); // accept, then never read
				}
				catch (IOException oEx)
				{
					return null;
				}
			});

			byte[] yBody = new byte[32 * 1024 * 1024]; // far more than the socket buffers hold
			long lStart = System.currentTimeMillis();
			Exception oError = null;
			try
			{
				HttpPost.send("http://127.0.0.1:" + oServer.getLocalPort() + "/tcmreply", yBody, null, 1000, 1500);
			}
			catch (Exception oEx)
			{
				oError = oEx;
			}
			long lElapsed = System.currentTimeMillis() - lStart;
			assertTrue(oError instanceof SocketTimeoutException, "send: a receiver that stops reading makes the send fail with a timeout (" + oError + ")");
			assertTrue(lElapsed >= 1000 && lElapsed < 6000, "send: the send gives up at the deadline (" + lElapsed + " ms for a 1500 ms deadline)");

			Socket oSocket = oAccepted.get(5, TimeUnit.SECONDS);
			assertTrue(oSocket != null && isClosedByPeer(oSocket), "send: the connection is closed after the timeout");
			if (oSocket != null)
				oSocket.close();
		}
	}


	@Test
	void refused()
		throws Exception
	{
		int nPort;
		try (ServerSocket oServer = new ServerSocket(0, 1, InetAddress.getLoopbackAddress()))
		{
			nPort = oServer.getLocalPort(); // closed again, so nothing listens on it
		}
		long lStart = System.currentTimeMillis();
		boolean bFailed = false;
		try
		{
			HttpPost.send("http://127.0.0.1:" + nPort + "/tcmreply", new byte[10], null, 1000, 5000);
		}
		catch (IOException oEx)
		{
			bFailed = true;
		}
		assertTrue(bFailed && System.currentTimeMillis() - lStart < 5000, "send: a refused connection fails quickly");
	}


	/**
	 * Reads what the client sent until the stream ends, which shows that the
	 * client closed the connection.
	 */
	private static boolean isClosedByPeer(Socket oSocket)
		throws IOException
	{
		oSocket.setSoTimeout(5000);
		InputStream oIn = oSocket.getInputStream();
		byte[] yBuf = new byte[65536];
		try
		{
			while (oIn.read(yBuf) >= 0)
			{
			}
			return true;
		}
		catch (SocketTimeoutException oEx)
		{
			return false;
		}
		catch (SocketException oEx)
		{
			return true; // connection reset by the client
		}
	}
}
