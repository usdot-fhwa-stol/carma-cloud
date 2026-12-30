package cc.util;

import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;


/**
 * Sends HTTP POST requests that must finish within a deadline, so a receiver
 * that stops reading cannot hold a thread from a bounded pool forever.
 * A connect timeout does not limit how long writing the body can block, so a
 * watchdog closes the connection when the deadline passes.
 */
public final class HttpPost
{
	private static final ScheduledThreadPoolExecutor WATCHDOG = newWatchdog();


	private HttpPost()
	{
	}


	private static ScheduledThreadPoolExecutor newWatchdog()
	{
		ScheduledThreadPoolExecutor oWatchdog = new ScheduledThreadPoolExecutor(1, (Runnable oTask) ->
		{
			Thread oThread = new Thread(oTask, "httppost-deadline");
			oThread.setDaemon(true);
			return oThread;
		});
		oWatchdog.setRemoveOnCancelPolicy(true);
		oWatchdog.setKeepAliveTime(1, TimeUnit.MINUTES);
		oWatchdog.allowCoreThreadTimeOut(true); // no thread is left running while nothing is being sent
		return oWatchdog;
	}


	/**
	 * Posts a body as application/x-www-form-urlencoded. Does not wait for
	 * the response, as the callers never read it. The connection is closed
	 * when this returns, also on failure.
	 *
	 * @param sUrl where to send the request
	 * @param yBody the request body
	 * @param sContentEncoding value of the Content-Encoding header, or null
	 * for none
	 * @param nConnectTimeoutMs how long to wait for the connection
	 * @param nDeadlineMs how long connecting and sending may take in all
	 * @throws IOException if the request cannot be sent in time
	 */
	public static void send(String sUrl, byte[] yBody, String sContentEncoding, int nConnectTimeoutMs, int nDeadlineMs)
	   throws IOException
	{
		HttpURLConnection oConn = (HttpURLConnection)new URL(sUrl).openConnection();
		ScheduledFuture<?> oDeadline = WATCHDOG.schedule(oConn::disconnect, nDeadlineMs, TimeUnit.MILLISECONDS);
		boolean bOnTime;
		try
		{
			oConn.setConnectTimeout(Math.min(nConnectTimeoutMs, nDeadlineMs));
			oConn.setReadTimeout(nDeadlineMs);
			oConn.setFixedLengthStreamingMode(yBody.length);
			if (sContentEncoding != null)
				oConn.setRequestProperty("Content-Encoding", sContentEncoding);
			oConn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
			oConn.setDoOutput(true);
			oConn.setRequestMethod("POST");
			oConn.connect();
			try (OutputStream oOut = oConn.getOutputStream())
			{
				oOut.write(yBody);
			}
			// The body stream does not report a write that failed because the
			// watchdog closed the connection, so check whether it did
			bOnTime = oDeadline.cancel(false);
		}
		catch (IOException oEx)
		{
			if (oDeadline.isDone() && !oDeadline.isCancelled())
			{
				SocketTimeoutException oTimeout = new SocketTimeoutException(sUrl + " did not accept the request within " + nDeadlineMs + " ms");
				oTimeout.initCause(oEx);
				throw oTimeout;
			}
			throw oEx;
		}
		finally
		{
			oDeadline.cancel(false);
			oConn.disconnect();
		}
		if (!bOnTime)
			throw new SocketTimeoutException(sUrl + " did not accept the request within " + nDeadlineMs + " ms");
	}
}
