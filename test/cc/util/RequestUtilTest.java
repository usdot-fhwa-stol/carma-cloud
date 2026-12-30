package cc.util;

import cc.test.Http;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;


/**
 * Tests the request body size limit and the bounded thread pools used by the
 * vehicle and RSU servlets.
 */
public final class RequestUtilTest
{
	@Test
	void bodyLimit()
		throws Exception
	{
		String s10 = "0123456789";
		assertTrue(s10.equals(RequestUtil.readBody(Http.post("/", s10, true), 10)), "readBody: a body at the limit is returned");
		assertTrue(s10.equals(RequestUtil.readBody(Http.post("/", s10, false), 10)), "readBody: a body at the limit without Content-Length is returned");
		assertTrue(RequestUtil.readBody(Http.post("/", s10 + "x", true), 10) == null, "readBody: a Content-Length over the limit is refused");
		assertTrue(RequestUtil.readBody(Http.post("/", s10 + "x", false), 10) == null, "readBody: a body over the limit without Content-Length is refused");
		assertTrue("".equals(RequestUtil.readBody(Http.post("/", "", true), 10)), "readBody: an empty body is returned as empty text");
	}


	@Test
	void poolSaturation()
		throws Exception
	{
		ThreadPoolExecutor oPool = RequestUtil.newBoundedPool("testpool", 1, 1);
		try
		{
			CountDownLatch oStarted = new CountDownLatch(1);
			CountDownLatch oRelease = new CountDownLatch(1);
			AtomicReference<Thread> oWorker = new AtomicReference();
			oPool.execute(() ->
			{
				oWorker.set(Thread.currentThread());
				oStarted.countDown();
				awaitQuietly(oRelease);
			});
			assertTrue(oStarted.await(5, TimeUnit.SECONDS), "newBoundedPool: the task starts");
			assertTrue(oWorker.get().getName().startsWith("testpool-") && oWorker.get().isDaemon(), "newBoundedPool: threads are named and do not keep the JVM running");
			oPool.execute(() -> {}); // waits in the queue

			boolean bRejected = false;
			try
			{
				oPool.execute(() -> {});
			}
			catch (RejectedExecutionException oEx)
			{
				bRejected = true;
			}
			assertTrue(bRejected, "newBoundedPool: with the thread busy and the queue full, a new task is rejected");

			oRelease.countDown();
			assertTrue(waitIdle(oPool, 5000), "newBoundedPool: the queue empties once the thread is free");
			AtomicBoolean bRan = new AtomicBoolean();
			CountDownLatch oDone = new CountDownLatch(1);
			oPool.execute(() ->
			{
				bRan.set(true);
				oDone.countDown();
			});
			assertTrue(oDone.await(5, TimeUnit.SECONDS) && bRan.get(), "newBoundedPool: accepts and runs tasks again after it recovers");
		}
		finally
		{
			oPool.shutdownNow();
		}
	}


	@Test
	void positiveInt()
	{
		assertTrue(RequestUtil.positiveInt(null, 7) == 7 && RequestUtil.positiveInt(" ", 7) == 7, "positiveInt: a missing value gives the default");
		assertTrue(RequestUtil.positiveInt(" 12 ", 7) == 12, "positiveInt: a positive value is used");
		for (String sBad : new String[]{"0", "-1", "abc"})
		{
			boolean bThrown = false;
			try
			{
				RequestUtil.positiveInt(sBad, 7);
			}
			catch (IllegalArgumentException oEx)
			{
				bThrown = true;
			}
			assertTrue(bThrown, "positiveInt: \"" + sBad + "\" is refused");
		}
	}


	public static void awaitQuietly(CountDownLatch oLatch)
	{
		try
		{
			oLatch.await(30, TimeUnit.SECONDS);
		}
		catch (InterruptedException oEx)
		{
			Thread.currentThread().interrupt();
		}
	}


	/**
	 * Waits until a pool has no running or waiting tasks.
	 */
	public static boolean waitIdle(ThreadPoolExecutor oPool, long lTimeoutMs)
		throws InterruptedException
	{
		long lEnd = System.currentTimeMillis() + lTimeoutMs;
		while (System.currentTimeMillis() < lEnd)
		{
			if (oPool.getActiveCount() == 0 && oPool.getQueue().isEmpty())
				return true;
			Thread.sleep(10);
		}
		return false;
	}
}
