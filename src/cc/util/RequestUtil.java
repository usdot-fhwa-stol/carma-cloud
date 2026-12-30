package cc.util;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.servlet.http.HttpServletRequest;


/**
 * Helpers for servlets that receive messages from vehicles and RSUs.
 */
public final class RequestUtil
{
	private RequestUtil()
	{
	}


	/**
	 * Reads the request body, one character per byte, up to a size limit.
	 *
	 * @param oReq the request
	 * @param nMaxBytes the largest body accepted
	 * @return the body, or null if it is larger than nMaxBytes
	 * @throws IOException if the body cannot be read
	 */
	public static String readBody(HttpServletRequest oReq, int nMaxBytes)
	   throws IOException
	{
		if (oReq.getContentLengthLong() > nMaxBytes)
			return null;

		byte[] yBuf = new byte[nMaxBytes + 1];
		int nTotal = 0;
		try (BufferedInputStream oIn = new BufferedInputStream(oReq.getInputStream()))
		{
			int nRead;
			while (nTotal < yBuf.length && (nRead = oIn.read(yBuf, nTotal, yBuf.length - nTotal)) >= 0)
				nTotal += nRead;
		}
		if (nTotal > nMaxBytes)
			return null;

		return new String(yBuf, 0, nTotal, StandardCharsets.ISO_8859_1);
	}


	/**
	 * Creates a thread pool with a fixed number of threads and a bounded
	 * queue. When the queue is full, execute throws
	 * java.util.concurrent.RejectedExecutionException.
	 *
	 * @param sName prefix for the thread names
	 * @param nThreads number of threads
	 * @param nQueue number of tasks that can wait for a thread
	 * @return the thread pool
	 */
	public static ThreadPoolExecutor newBoundedPool(String sName, int nThreads, int nQueue)
	{
		AtomicInteger nCount = new AtomicInteger();
		ThreadFactory oFactory = (Runnable oTask) ->
		{
			Thread oThread = new Thread(oTask, sName + "-" + nCount.incrementAndGet());
			oThread.setDaemon(true);
			return oThread;
		};
		return new ThreadPoolExecutor(nThreads, nThreads, 0L, TimeUnit.MILLISECONDS,
		   new ArrayBlockingQueue<>(nQueue), oFactory);
	}


	/**
	 * Reads a positive integer servlet init parameter.
	 *
	 * @param sValue the parameter value, or null if it is not set
	 * @param nDefault value to use when the parameter is not set
	 * @return the value
	 * @throws IllegalArgumentException if the value is not a positive integer
	 */
	public static int positiveInt(String sValue, int nDefault)
	{
		if (sValue == null || sValue.trim().isEmpty())
			return nDefault;
		int nValue = Integer.parseInt(sValue.trim());
		if (nValue < 1)
			throw new IllegalArgumentException("must be a positive integer: " + sValue);
		return nValue;
	}
}
