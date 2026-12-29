package cc.rsu;

import java.time.Instant;
import java.util.ArrayList;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.json.JSONArray;
import org.json.JSONObject;

public class RSUService {
	protected static final Logger LOGGER = LogManager.getRootLogger();

	public RSUService() {
		super();
	}

	/**
	 * Builds a new list instead of changing existingRsus, because BSM tasks
	 * may be iterating over it on other threads.
	 *
	 * @param newRSULoc    New RSU location parsed from the request sent by v2xhub
	 * @param existingRsus The list of existing RSU locations and their bounding
	 *                     boxes. It is not changed.
	 * @param boundingBoxRadius in meter
	 * @return The updated list of RSU locations
	 */
	public static ArrayList<RSUBoundingbox> RegisteringRSU(RSULocation newRSULoc, ArrayList<RSUBoundingbox> existingRsus,
			double boundingBoxRadius) {
		if (newRSULoc == null) {
			LOGGER.debug("Cannot parse new RSU Register request.");
			return existingRsus;
		}
		ArrayList<RSUBoundingbox> updatedRsus = new ArrayList<RSUBoundingbox>();
		if (existingRsus != null) {
			// check if the new RSU is already registered. If yes, replace existing RSU with
			// new request RSU. Each RSU is connected to one v2xhub which identified v2xhub
			// port
			for (RSUBoundingbox rsu : existingRsus) {
				if (rsu.getCenterLoc().v2xhub_port != newRSULoc.v2xhub_port) {
					updatedRsus.add(rsu);
				}
			}
		}

		// Update RSU register timestamp
		newRSULoc.last_update_at = Instant.now();
		updatedRsus.add(new RSUBoundingbox(newRSULoc, boundingBoxRadius));
		return updatedRsus;
	}

	/**
	 * 
	 * @param rsuList An array list of RSUBoundingbox object
	 * @return Serialized JSONArray that contains the list of RSUs
	 */

	public static JSONArray serializeRSUList(ArrayList<RSUBoundingbox> rsuList) {
		JSONArray rsuArr = new JSONArray();
		if (rsuList != null) {
			for (RSUBoundingbox item : rsuList) {
				JSONObject rsuJson = new JSONObject();
				rsuJson.put("id", item.getCenterLoc().id);
				rsuJson.put("latitude", item.getCenterLoc().latitude);
				rsuJson.put("longitude", item.getCenterLoc().longitude);
				rsuJson.put("v2xhub_port", item.getCenterLoc().v2xhub_port);
				rsuJson.put("last_update_at", item.getCenterLoc().last_update_at);
				rsuJson.put("bounding_box_coordinates", item.getBoundingBoxLatLngCoordinates());
				rsuArr.put(rsuJson);
			}
		}
		return rsuArr;
	}

	/**
	 * @param bsmReqList An array list of BSMRequest object
	 * @return Serialized JSONArray that contains the list of BSM Request
	 */
	public static JSONArray serializeBSMList(ArrayList<BSMRequest> bsmReqList) {
		JSONArray rsuArr = new JSONArray();
		if (bsmReqList != null) {
			for (BSMRequest item : bsmReqList) {
				JSONObject rsuJson = new JSONObject();
				rsuJson.put("id", item.getId());
				JSONArray routeArr = new JSONArray();
				for (Position p : item.getRoute()) {
					JSONArray pointArr = new JSONArray();
					pointArr.put(p.getLatitude());
					pointArr.put(p.getlongitude());
					routeArr.put(pointArr);
				}
				rsuJson.put("route", routeArr);
				rsuJson.put("last_update_at", item.getLast_update_at());
				rsuArr.put(rsuJson);
			}
		}
		return rsuArr;
	}

}
