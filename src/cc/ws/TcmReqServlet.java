/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package cc.ws;

import cc.ctrl.TrafCtrl;
import cc.ctrl.CtrlIndex;
import cc.ctrl.TcBounds;
import cc.ctrl.TcmReqParser2;
import cc.ctrl.TcmReq;
import cc.ctrl.TcmReqParser;
import cc.ctrl.TrafCtrlEnums;
import cc.ctrl.proc.ProcCtrl;
import cc.geosrv.Mercator;
import cc.util.FileUtil;
import cc.util.Geo;
import cc.util.RequestUtil;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedWriter;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.zip.GZIPOutputStream;
import javax.servlet.ServletConfig;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.xml.sax.SAXException;


/**
 *
 * @author aaron.cherney
 */
public class TcmReqServlet extends HttpServlet
{
	protected static final Logger LOGGER = LogManager.getLogger(TcmReqServlet.class);
	private static final int MAX_BODY_BYTES = 65536;

	private ThreadPoolExecutor m_oExecutor;
	private int m_nMaxTiles = 50000;
	private int m_nMaxCtrls = 10000;

	private int m_nExplodeDistForXml = 0;
	private boolean m_bRemoveWidth = false;
	private int m_nPolyStep = 50;
	private static int[] IGNORE_CTRLS;
	static
	{
		IGNORE_CTRLS = new int[]{TrafCtrlEnums.getCtrl("pavement"), TrafCtrlEnums.getCtrl("debug")};
		java.util.Arrays.sort(IGNORE_CTRLS);
	}
	
	
	@Override
	public void init(ServletConfig oConfig)
	   throws ServletException
	{
		super.init(oConfig);
		try
		{
			int nThreads = RequestUtil.positiveInt(oConfig.getInitParameter("threads"), 8);
			int nQueue = RequestUtil.positiveInt(oConfig.getInitParameter("queue"), 100);
			m_oExecutor = RequestUtil.newBoundedPool("tcmreq", nThreads, nQueue);
			m_nMaxTiles = RequestUtil.positiveInt(oConfig.getInitParameter("maxtiles"), m_nMaxTiles);
			m_nMaxCtrls = RequestUtil.positiveInt(oConfig.getInitParameter("maxctrls"), m_nMaxCtrls);
		}
		catch (IllegalArgumentException oEx)
		{
			throw new ServletException(oEx);
		}

		String sRemoveWidth = oConfig.getInitParameter("removewidth");
		if (sRemoveWidth != null)
			m_bRemoveWidth = Boolean.parseBoolean(sRemoveWidth);
		
		String sExplodeDistForXml = oConfig.getInitParameter("xmldist");
		if (sExplodeDistForXml != null)
		{
			int nExplode = Integer.parseInt(sExplodeDistForXml);
			if (nExplode == 0)
				return;
			if (nExplode < ProcCtrl.g_dExplodeStep * 100)
				nExplode = (int)(ProcCtrl.g_dExplodeStep * 100);
			m_nExplodeDistForXml = nExplode;
		}
		
		String sPolyStep = oConfig.getInitParameter("polystep");
		if (sPolyStep != null)
			m_nPolyStep = Integer.parseInt(sPolyStep);
	}
	
	
	@Override
	public void destroy()
	{
		if (m_oExecutor != null)
			m_oExecutor.shutdownNow();
	}
	
	
	@Override
	public void doPost(HttpServletRequest oReq, HttpServletResponse oRes)
	   throws ServletException, IOException
	{
		String sHost = oReq.getRemoteAddr();
		String sReq = RequestUtil.readBody(oReq, MAX_BODY_BYTES);
		if (sReq == null)
		{
			LOGGER.warn("TCR from " + sHost + " is larger than " + MAX_BODY_BYTES + " bytes");
			oRes.sendError(HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE);
			return;
		}
		
		TcmReqParser oReqParser;
		TcmReq oTcmReq;
		try // parse and check the request here, so an invalid one gets 400 and never uses a pool thread
		{
			int nPos = sReq.indexOf('<');
			if (nPos < 0)
				throw new SAXException("the request is not XML");
			String sXml = sReq.substring(nPos);
			if (sXml.contains("<tcrV01>"))
				oReqParser = new TcmReqParser();
			else
				oReqParser = new TcmReqParser2();

			oTcmReq = oReqParser.parseRequest(new ByteArrayInputStream(sXml.getBytes(StandardCharsets.UTF_8)));
			long lTiles = countTiles(oTcmReq, CtrlTiles.g_nZoom);
			if (lTiles > m_nMaxTiles)
				throw new SAXException("the bounds cover " + lTiles + " map tiles, more than the " + m_nMaxTiles + " allowed");
		}
		catch (Exception oEx)
		{
			LOGGER.warn("Refused TCR from " + sHost + ": " + oEx.getMessage());
			oRes.sendError(HttpServletResponse.SC_BAD_REQUEST, oEx.getMessage());
			return;
		}
		
		try
		{
			m_oExecutor.execute(() -> processRequest(sHost, oReqParser, oTcmReq));
		}
		catch (RejectedExecutionException oEx)
		{
			LOGGER.warn("TCR queue is full, rejecting TCR from " + sHost);
			oRes.sendError(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
			return;
		}
		LOGGER.debug(sHost + sReq);
	}


	/**
	 * Counts the map tiles that the bounds of a request cover, which is how
	 * many tile index files processing it may read.
	 *
	 * @param oTcmReq the request
	 * @param nZoom zoom level of the tiles
	 * @return the number of tiles, counting a tile again for each bounds that
	 * covers it
	 */
	static long countTiles(TcmReq oTcmReq, int nZoom)
	{
		long lTiles = 0;
		for (TcBounds oBounds : oTcmReq.m_oBounds)
		{
			int[] nTileIndices = getTileIndices(oBounds, new double[4], new double[oBounds.m_nCorners.length], nZoom);
			lTiles += Math.max(0L, (long)nTileIndices[2] - nTileIndices[0] + 1) * Math.max(0L, (long)nTileIndices[3] - nTileIndices[1] + 1);
		}
		return lTiles;
	}


	/**
	 * Converts the corners of a bounds to Mercator meters and finds the
	 * tiles they intersect.
	 *
	 * @param oBounds the bounds
	 * @param dTcMercBounds receives the bounding box in Mercator meters:
	 * min x, min y, max x, max y
	 * @param dCorners receives the corners in Mercator meters, untwisted
	 * @param nZoom zoom level of the tiles
	 * @return the tile indices, limited to the map: min x, min y, max x, max y
	 */
	static int[] getTileIndices(TcBounds oBounds, double[] dTcMercBounds, double[] dCorners, int nZoom)
	{
		dTcMercBounds[0] = dTcMercBounds[1] = Double.MAX_VALUE;
		dTcMercBounds[2] = dTcMercBounds[3] = -Double.MAX_VALUE;
		for (int nIndex = 0; nIndex < oBounds.m_nCorners.length;)
		{
			double dX = Mercator.lonToMeters(Geo.fromIntDeg(oBounds.m_nCorners[nIndex]));
			dCorners[nIndex++] = dX;
			double dY = Mercator.latToMeters(Geo.fromIntDeg(oBounds.m_nCorners[nIndex]));
			dCorners[nIndex++] = dY;
			if (dX < dTcMercBounds[0])
				dTcMercBounds[0] = dX;
			if (dY < dTcMercBounds[1])
				dTcMercBounds[1] = dY;
			if (dX > dTcMercBounds[2])
				dTcMercBounds[2] = dX;
			if (dY > dTcMercBounds[3])
				dTcMercBounds[3] = dY;
		}
		Geo.untwist(dCorners);
		Mercator oM = Mercator.getInstance();
		int[] nTiles = new int[2];
		int[] nTileIndices = new int[4];
		oM.metersToTile(dTcMercBounds[0], dTcMercBounds[3], nZoom, nTiles); // determine the tiles the bounds intersect
		nTileIndices[0] = nTiles[0];
		nTileIndices[1] = nTiles[1];
		oM.metersToTile(dTcMercBounds[2], dTcMercBounds[1], nZoom, nTiles);
		nTileIndices[2] = nTiles[0];
		nTileIndices[3] = nTiles[1];
		int nMaxTile = (1 << nZoom) - 1; // tiles outside the map have no files, and keeping to the map keeps the loops from overflowing
		for (int nIndex = 0; nIndex < nTileIndices.length; nIndex++)
			nTileIndices[nIndex] = Math.max(0, Math.min(nMaxTile, nTileIndices[nIndex]));
		return nTileIndices;
	}

	
	/**
	 * Finds the controls inside the bounds of a TCR and sends them to the
	 * vehicle as TCMs. Runs on the thread pool.
	 *
	 * @param sHost address the TCR came from
	 * @param oReqParser the parser that read the TCR, with its port and list
	 * attributes
	 * @param oTcmReq the checked TCR
	 */
	private void processRequest(String sHost, TcmReqParser oReqParser, TcmReq oTcmReq)
	{
		try
		{
			long lNow = TimeSource.getInstance().currentTimeMillis();
			ArrayList<TrafCtrl> oResCtrls = new ArrayList();
			ArrayList<TileIds> oTiles = new ArrayList(50);
			ArrayList<byte[]> oProcessed = new ArrayList(1000);
			TrafCtrl oTrafCtrlSearch = new TrafCtrl();
			oTrafCtrlSearch.m_yId = new byte[16];
			TileIds oTileIdsSearch = new TileIds();
			int nMsgTot = 0;
			boundsLoop:
			for (TcBounds oBounds : oTcmReq.m_oBounds)
			{
				double[] dTcMercBounds = new double[4];
				double[] dCorners = new double[oBounds.m_nCorners.length];
				int[] nTileIndices = getTileIndices(oBounds, dTcMercBounds, dCorners, CtrlTiles.g_nZoom);
				for (int nTileX = nTileIndices[0]; nTileX <= nTileIndices[2]; nTileX++) // for each tile
				{
					for (int nTileY = nTileIndices[1]; nTileY <= nTileIndices[3]; nTileY++)
					{
						Path oIndexFile = Paths.get(String.format(CtrlTiles.g_sTdFileFormat, nTileX, CtrlTiles.g_nZoom, nTileX, nTileY) + ".ndx");
						if (!Files.exists(oIndexFile)) // check if the index file exists
							continue;

						oTileIdsSearch.setIndices(nTileX, nTileY);
						int nIndex = Collections.binarySearch(oTiles, oTileIdsSearch);
						if (nIndex < 0) // if the tile index file has not been loaded
						{
							TileIds oTile = new TileIds(nTileX, nTileY, 1000);
							nIndex = ~nIndex;
							oTiles.add(nIndex, oTile);
							try (DataInputStream oIn = new DataInputStream(new BufferedInputStream(FileUtil.newInputStream(oIndexFile)))) // read the index file to find which controls are in the tile
							{
								while (oIn.available() > 0)
								{
									CtrlIndex oIndex = new CtrlIndex(oIn);
									if (oBounds.m_lOldest <= oIndex.m_lStart && oIndex.m_lEnd > lNow && java.util.Arrays.binarySearch(IGNORE_CTRLS, oIndex.m_nType) < 0 && Geo.boundingBoxesIntersect(dTcMercBounds, oIndex.m_dBB)) // skip out controls and control types to ignore
										oTile.add(oIndex.m_yId);
								}
							}
						}

						TileIds oTile = oTiles.get(nIndex);
						oResCtrls.ensureCapacity(oResCtrls.size() + oTile.size());
						for (byte[] yId : oTile)
						{
							int nProcessIndex = Collections.binarySearch(oProcessed, yId, TrafCtrl.ID_COMP);
							if (nProcessIndex < 0)
								oProcessed.add(~nProcessIndex, yId);
							else
								continue;
							
							String sFile = CtrlTiles.g_sCtrlDir + TrafCtrl.getId(yId) + ".bin";
							Path oCtrlFile = Paths.get(sFile);
	
							if (!Files.exists(oCtrlFile))
								continue;
							TrafCtrl oCtrl;
							try (DataInputStream oIn = new DataInputStream(new BufferedInputStream(FileUtil.newInputStream(oCtrlFile))))
							{
								oCtrl = new TrafCtrl(oIn, true, false);
							}
							
							if (Geo.ctrlIntersectBounds(dCorners, oCtrl, m_nPolyStep))
							{
								if (oResCtrls.size() == m_nMaxCtrls)
								{
									LOGGER.warn("TCR " + oTcmReq.m_sReqId + " from " + sHost + " matches more than " + m_nMaxCtrls + " controls, sending only the first " + m_nMaxCtrls);
									break boundsLoop;
								}
								oResCtrls.add(oCtrl);
								oCtrl.preparePoints(m_nExplodeDistForXml);
								nMsgTot += (oCtrl.size() / 256 + 1);
							}
						}
					}
				}
			}			

			int nMsgCount = 1;
			if (oReqParser.m_bList)
				nMsgTot = oResCtrls.size();
			
			StringBuilder sBuf = new StringBuilder(nMsgTot * 2048);

			for (int nCtrlIndex = 0; nCtrlIndex < oResCtrls.size(); nCtrlIndex++)
			{
				TrafCtrl oCtrl = oResCtrls.get(nCtrlIndex);
				int nParts = oCtrl.size() / 256 + 1;
				if (oReqParser.m_bList)
					nParts = 1;
				for (int nIndex = 0; nIndex < nParts; nIndex++)
				{
					if (nIndex == 0)
						oCtrl.getXml(sBuf, oTcmReq.m_sReqId, oTcmReq.m_nReqSeq, nMsgCount, nMsgTot, oTcmReq.m_sVersion, true, 0, m_bRemoveWidth, oReqParser.m_bList);
					else
						oCtrl.getXml(sBuf, oTcmReq.m_sReqId, oTcmReq.m_nReqSeq, nMsgCount, nMsgTot, oTcmReq.m_sVersion, false, nIndex * 256 - 1, m_bRemoveWidth, oReqParser.m_bList);
					++nMsgCount;

					if (!oReqParser.m_bList)
					{
						HttpURLConnection oHttpClient = (HttpURLConnection)new URL(String.format("http://%s:%d/tcmreply", sHost, oReqParser.m_nPort)).openConnection();
						oHttpClient.setFixedLengthStreamingMode(sBuf.length());
						oHttpClient.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
						oHttpClient.setDoOutput(true);
						oHttpClient.setRequestMethod("POST");
						oHttpClient.setConnectTimeout(1000);

						try
						{
							oHttpClient.connect(); // send post request

							try (BufferedWriter oOut = new BufferedWriter(new OutputStreamWriter(oHttpClient.getOutputStream())))
							{
								oOut.append(sBuf);
							}

							oHttpClient.disconnect();
						}
						catch (Exception oEx)
						{
							oEx.printStackTrace();
						}
						LOGGER.debug(sBuf);
					}
				}
			}
			
			if (oReqParser.m_bList)
			{
				String sUrl = String.format("http://%s:%d/tcmreply", sHost, oReqParser.m_nPort);
				HttpURLConnection oHttpClient = (HttpURLConnection)new URL(sUrl).openConnection();
				oHttpClient.setRequestProperty("Content-Encoding", "gzip");
				oHttpClient.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
				oHttpClient.setDoOutput(true);
				oHttpClient.setRequestMethod("POST");
				oHttpClient.setConnectTimeout(1000);
				try (ByteArrayOutputStream oBaos = new ByteArrayOutputStream(sBuf.length()))
				{
					try (BufferedWriter oOut = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(oBaos))))
					{
						oOut.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?><TrafficControlMessageList>").append(sBuf).append("</TrafficControlMessageList>");
					}
					oHttpClient.setFixedLengthStreamingMode(oBaos.size());
					try
					{
						oHttpClient.connect(); // send post request
						try (BufferedOutputStream oOut = new BufferedOutputStream(oHttpClient.getOutputStream()))
						{
							oOut.write(oBaos.toByteArray());
						}
						
						oHttpClient.disconnect();
					}
					catch (Exception oEx)
					{
						LOGGER.error(sUrl, oEx);
					}
				}
				sBuf.insert(0, "<?xml version=\"1.0\" encoding=\"UTF-8\"?><TrafficControlMessageList>");
				sBuf.append("</TrafficControlMessageList>");
				LOGGER.debug(sBuf);
			}
		}
		catch (Exception oEx)
		{
			LOGGER.error(oEx, oEx);
		}
	}


	private class TileIds extends ArrayList<byte[]> implements Comparable<TileIds>
	{
		int m_nX;
		int m_nY;


		TileIds()
		{
		}


		TileIds(int nX, int nY, int nInitSize)
		{
			super(nInitSize);
			setIndices(nX, nY);
		}


		void setIndices(int nX, int nY)
		{
			m_nX = nX;
			m_nY = nY;
		}


		@Override
		public int compareTo(TileIds o)
		{
			int nReturn = Integer.compare(m_nX, o.m_nX);
			if (nReturn == 0)
				nReturn = Integer.compare(m_nY, o.m_nY);
			
			return nReturn;
		}
	}
}
