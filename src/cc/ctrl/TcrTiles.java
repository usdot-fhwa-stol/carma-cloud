package cc.ctrl;

import cc.geosrv.Mercator;
import cc.util.Geo;


/**
 * Finds the map tiles that the bounds of a traffic control request (TCR)
 * cover. TcmReqServlet reads the tile index file of each of these tiles.
 */
public final class TcrTiles
{
	private TcrTiles()
	{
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
	public static int[] getTileIndices(TcBounds oBounds, double[] dTcMercBounds, double[] dCorners, int nZoom)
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
		// The request's coordinates are not range checked, so corners can be
		// off the map. Tiles there have no files. Keeping the indices on the
		// map makes count() match what is read and keeps the loops over the
		// indices from overflowing.
		int nMaxTile = (1 << nZoom) - 1;
		for (int nIndex = 0; nIndex < nTileIndices.length; nIndex++)
			nTileIndices[nIndex] = Math.max(0, Math.min(nMaxTile, nTileIndices[nIndex]));
		return nTileIndices;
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
	public static long count(TcmReq oTcmReq, int nZoom)
	{
		long lTiles = 0;
		for (TcBounds oBounds : oTcmReq.m_oBounds)
		{
			int[] nTileIndices = getTileIndices(oBounds, new double[4], new double[oBounds.m_nCorners.length], nZoom);
			lTiles += ((long)nTileIndices[2] - nTileIndices[0] + 1) * ((long)nTileIndices[3] - nTileIndices[1] + 1);
		}
		return lTiles;
	}
}
