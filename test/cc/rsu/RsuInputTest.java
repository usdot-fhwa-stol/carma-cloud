package cc.rsu;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;


/**
 * Tests the parsing of RSU registrations and BSM requests, the V2X Hub port
 * list and RSU registry updates.
 */
public final class RsuInputTest
{
	static final String BSM_ID = "00142a1b2c3d";
	private static final String POINT = "<point><latitude>389500000</latitude><longitude>-771500000</longitude></point>";


	static String rsu(String sId, String sLat, String sLon, String sPort)
	{
		return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><RSULocationRequest>"
			+ (sId == null ? "" : "<id>" + sId + "</id>")
			+ (sLat == null ? "" : "<latitude>" + sLat + "</latitude>")
			+ (sLon == null ? "" : "<longitude>" + sLon + "</longitude>")
			+ (sPort == null ? "" : "<v2xhubPort>" + sPort + "</v2xhubPort>")
			+ "</RSULocationRequest>";
	}


	static String bsm(String sId, String sRoute, String sPort)
	{
		return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><BSMRequest>"
			+ (sId == null ? "" : "<id>" + sId + "</id>")
			+ (sRoute == null ? "" : "<route>" + sRoute + "</route>")
			+ (sPort == null ? "" : "<v2xhubPort>" + sPort + "</v2xhubPort>")
			+ "</BSMRequest>";
	}


	private static RSULocation parseRsu(RSULocationParser oParser, String sXml)
	{
		return oParser.parseRequest(new ByteArrayInputStream(sXml.getBytes(StandardCharsets.UTF_8)));
	}


	private static BSMRequest parseBsm(BSMRequestParser oParser, String sXml)
	{
		return oParser.parseRequest(new ByteArrayInputStream(sXml.getBytes(StandardCharsets.UTF_8)));
	}


	@Test
	void ports()
	{
		V2xHubPorts oPorts = new V2xHubPorts("44444, 45000-45010");
		assertTrue(oPorts.isAllowed(44444) && oPorts.isAllowed(45000) && oPorts.isAllowed(45010), "V2xHubPorts: listed ports and ranges are allowed");
		assertTrue(!oPorts.isAllowed(44445) && !oPorts.isAllowed(22) && !oPorts.isAllowed(8080) && !oPorts.isAllowed(45011), "V2xHubPorts: other ports are refused");
		assertTrue(!oPorts.isAllowed(0) && !oPorts.isAllowed(-1) && !oPorts.isAllowed(65536), "V2xHubPorts: ports outside 1 to 65535 are refused");
		assertTrue(new V2xHubPorts("").isEmpty() && new V2xHubPorts(null).isEmpty() && !new V2xHubPorts("").isAllowed(44444), "V2xHubPorts: an empty list allows no port");
		assertTrue("44444,45000-45010".equals(oPorts.toString()), "V2xHubPorts: toString lists the ports");
		for (String sBad : new String[]{"5-3", "abc", "1-2-3", "70000", "0", "-5"})
		{
			boolean bThrown = false;
			try
			{
				new V2xHubPorts(sBad);
			}
			catch (IllegalArgumentException oEx)
			{
				bThrown = true;
			}
			assertTrue(bThrown, "V2xHubPorts: the list \"" + sBad + "\" is refused at startup");
		}
		assertTrue(V2xHubPorts.parsePort("1") == 1 && V2xHubPorts.parsePort(" 65535 ") == 65535, "parsePort: accepts 1 to 65535");
		boolean bAllBad = true;
		for (String sBad : new String[]{null, "", "0", "65536", "-1", "+1", "1e3", "0x10", "44444/x", "４４４４"})
			bAllBad &= V2xHubPorts.parsePort(sBad) == -1;
		assertTrue(bAllBad, "parsePort: refuses 0, numbers over 65535, signs, other notations and non ASCII digits");
	}


	@Test
	void rsuRegistration()
	{
		RSULocationParser oParser = new RSULocationParser();
		RSULocation oLoc = parseRsu(oParser, rsu("rsu-1", "3895000000", "-7715000000", "44444"));
		assertTrue(oLoc != null && "rsu-1".equals(oLoc.id) && oLoc.latitude == 38.95 && oLoc.longitude == -77.15 && oLoc.v2xhub_port == 44444, "RSULocationParser: a complete registration is parsed");

		String[][] sBad = new String[][]
		{
			{"port only (reviewer's case)", rsu(null, null, null, "44444"), "id is required"},
			{"no id", rsu(null, "3895000000", "-7715000000", "44444"), "id is required"},
			{"blank id", rsu("  ", "3895000000", "-7715000000", "44444"), "id must have"},
			{"id over 255 characters", rsu(new String(new char[256]).replace('\0', 'a'), "3895000000", "-7715000000", "44444"), "id must have"},
			{"no latitude", rsu("rsu-1", null, "-7715000000", "44444"), "latitude and longitude are required"},
			{"no longitude", rsu("rsu-1", "3895000000", null, "44444"), "latitude and longitude are required"},
			{"no port", rsu("rsu-1", "3895000000", "-7715000000", null), "v2xhubPort is required"},
			{"latitude over 90 degrees", rsu("rsu-1", "9000000001", "-7715000000", "44444"), "latitude must be"},
			{"longitude under -180 degrees", rsu("rsu-1", "3895000000", "-18000000001", "44444"), "longitude must be"},
			{"latitude not a number", rsu("rsu-1", "north", "-7715000000", "44444"), "latitude must be"},
			{"port 0", rsu("rsu-1", "3895000000", "-7715000000", "0"), "v2xhubPort must be"},
			{"port 70000", rsu("rsu-1", "3895000000", "-7715000000", "70000"), "v2xhubPort must be"},
			{"two ports", rsu("rsu-1", "3895000000", "-7715000000", "44444</v2xhubPort><v2xhubPort>22"), "more than one v2xhubPort"},
			{"wrong root element", "<BSMRequest><id>a</id></BSMRequest>", "root element must be RSULocationRequest"},
			{"empty body", "", "Premature end of file"},
			{"malformed XML", "<RSULocationRequest><id>a</RSULocationRequest>", "must be terminated"},
		};
		for (String[] sCase : sBad)
		{
			RSULocation oResult = parseRsu(oParser, sCase[1]);
			assertTrue(oResult == null && oParser.getError() != null && oParser.getError().contains(sCase[2]), "RSULocationParser: " + sCase[0] + " is refused (" + oParser.getError() + ")");
		}
	}


	@Test
	void bsmRequest()
	{
		BSMRequestParser oParser = new BSMRequestParser();
		BSMRequest oReq = parseBsm(oParser, bsm(BSM_ID, POINT + POINT, "44444"));
		assertTrue(oReq != null && BSM_ID.equals(oReq.getId()) && oReq.getRoute().size() == 2
			&& oReq.getRoute().get(0).getLatitude() == 38.95 && oReq.getRoute().get(0).getlongitude() == -77.15 && oReq.v2xhub_port == 44444, "BSMRequestParser: a complete request is parsed");
		assertTrue(parseBsm(oParser, bsm(BSM_ID, POINT, null)) != null, "BSMRequestParser: v2xhubPort is optional");

		String[][] sBad = new String[][]
		{
			{"an empty request (reviewer's case)", "<BSMRequest></BSMRequest>", "id is required"},
			{"no route", bsm(BSM_ID, null, null), "route with at least one point is required"},
			{"a route without points", bsm(BSM_ID, "", null), "route with at least one point is required"},
			{"no id", bsm(null, POINT, null), "id is required"},
			{"an id that is not hexadecimal", bsm("00142a<", POINT, null).replace("<</id>", "&lt;</id>"), "hexadecimal"},
			{"an id with non ASCII digits", bsm("٣٣", POINT, null), "hexadecimal"},
			{"a point without longitude", bsm(BSM_ID, "<point><latitude>389500000</latitude></point>", null), "one latitude and one longitude"},
			{"a point with two latitudes", bsm(BSM_ID, "<point><latitude>1</latitude><latitude>2</latitude><longitude>3</longitude></point>", null), "more than one latitude"},
			{"latitude 900000001 (unavailable)", bsm(BSM_ID, "<point><latitude>900000001</latitude><longitude>-771500000</longitude></point>", null), "latitude must be"},
			{"longitude 1800000001 (unavailable)", bsm(BSM_ID, "<point><latitude>1</latitude><longitude>1800000001</longitude></point>", null), "longitude must be"},
			{"latitude outside a point", bsm(BSM_ID, "<latitude>1</latitude>", null), "latitude must be inside point"},
			{"a point outside the route", bsm(BSM_ID, POINT, null).replace("<route>" + POINT + "</route>", "<route></route>" + POINT), "point must be inside route"},
			{"two routes", bsm(BSM_ID, POINT, null).replace("</route>", "</route><route>" + POINT + "</route>"), "more than one route"},
			{"a bad port", bsm(BSM_ID, POINT, "abc"), "v2xhubPort must be"},
			{"wrong root element", rsu("rsu-1", "1", "1", "44444"), "root element must be BSMRequest"},
		};
		for (String[] sCase : sBad)
		{
			BSMRequest oResult = parseBsm(oParser, sCase[1]);
			assertTrue(oResult == null && oParser.getError() != null && oParser.getError().contains(sCase[2]), "BSMRequestParser: " + sCase[0] + " is refused (" + oParser.getError() + ")");
		}
		assertTrue(parseBsm(oParser, bsm(BSM_ID, POINT, null)) != null && oParser.getError() == null, "BSMRequestParser: a parser can be used again after a refused request");
	}


	/**
	 * SAX may deliver the text of one element in several characters calls.
	 * The reviewer saw port 44444 read as 444.
	 */
	@Test
	void splitText()
		throws Exception
	{
		RSULocationParser oRsu = new RSULocationParser();
		oRsu.rsu_loc = new RSULocation();
		oRsu.startElement("", "", "RSULocationRequest", null);
		oRsu.startElement("", "", "v2xhubPort", null);
		oRsu.characters("444".toCharArray(), 0, 3);
		oRsu.characters("44".toCharArray(), 0, 2);
		oRsu.endElement("", "", "v2xhubPort");
		assertTrue(oRsu.rsu_loc.v2xhub_port == 44444, "RSULocationParser: text split over two characters calls is joined (44444, not 44)");

		// the parser reports the text around a character reference in separate calls
		RSULocation oLoc = parseRsu(new RSULocationParser(), rsu("rsu-&#49;", "3895&#48;00000", "-7715000000", "444&#52;4"));
		assertTrue(oLoc != null && oLoc.v2xhub_port == 44444 && oLoc.latitude == 38.95 && "rsu-1".equals(oLoc.id), "RSULocationParser: text around character references is joined");

		BSMRequest oReq = parseBsm(new BSMRequestParser(), bsm("0014&#50;a", "<point><latitude>38950&#48;000</latitude><longitude>-771500000</longitude></point>", "444&#52;4"));
		assertTrue(oReq != null && "00142a".equals(oReq.getId()) && oReq.getRoute().get(0).getLatitude() == 38.95 && oReq.v2xhub_port == 44444, "BSMRequestParser: text around character references is joined");

		RSULocation oSpaced = parseRsu(new RSULocationParser(), "<RSULocationRequest>\n  <id>rsu-1</id>\n  <latitude>3895000000</latitude>\n  <longitude>-7715000000</longitude>\n  <v2xhubPort>44444</v2xhubPort>\n</RSULocationRequest>");
		assertTrue(oSpaced != null && oSpaced.v2xhub_port == 44444 && "rsu-1".equals(oSpaced.id), "RSULocationParser: whitespace between elements does not reach the values");
	}


	@Test
	void xxe()
		throws Exception
	{
		Path oSecret = Files.createTempFile("xxe", ".txt");
		try
		{
			Files.write(oSecret, "TOPSECRET".getBytes(StandardCharsets.UTF_8));
			String sDoctype = "<?xml version=\"1.0\"?><!DOCTYPE r [<!ENTITY x SYSTEM \"" + oSecret.toUri() + "\">]>";

			RSULocationParser oRsu = new RSULocationParser();
			RSULocation oLoc = parseRsu(oRsu, rsu("&x;", "1", "1", "44444").replace("<?xml version=\"1.0\" encoding=\"UTF-8\"?>", sDoctype));
			assertTrue(oLoc == null && oRsu.getError().contains("DOCTYPE"), "RSULocationParser: a DOCTYPE with an external entity is refused (" + oRsu.getError() + ")");

			BSMRequestParser oBsm = new BSMRequestParser();
			BSMRequest oReq = parseBsm(oBsm, sDoctype + "<BSMRequest><id>&x;</id><route>" + POINT + "</route></BSMRequest>");
			assertTrue(oReq == null && oBsm.getError().contains("DOCTYPE"), "BSMRequestParser: a DOCTYPE with an external entity is refused (" + oBsm.getError() + ")");

			String sLaughs = "<?xml version=\"1.0\"?><!DOCTYPE r [<!ENTITY a \"aaaaaaaaaa\"><!ENTITY b \"&a;&a;&a;&a;&a;&a;&a;&a;&a;&a;\">]>";
			assertTrue(parseBsm(oBsm, sLaughs + "<BSMRequest><id>&b;</id></BSMRequest>") == null && oBsm.getError().contains("DOCTYPE"), "BSMRequestParser: a DOCTYPE with nested internal entities is refused");
		}
		finally
		{
			Files.deleteIfExists(oSecret);
		}
	}


	@Test
	void registry()
	{
		ArrayList<RSUBoundingbox> oList = RSUService.RegisteringRSU(location("a", 44444), null, 20);
		oList = RSUService.RegisteringRSU(location("b", 44445), oList, 20);
		ArrayList<RSUBoundingbox> oBefore = new ArrayList(oList);

		ArrayList<RSUBoundingbox> oUpdated = RSUService.RegisteringRSU(location("a2", 44444), oList, 20);
		assertTrue(oList.equals(oBefore), "RegisteringRSU: the list given is not changed");
		assertTrue(oUpdated.size() == 2 && "b".equals(oUpdated.get(0).getCenterLoc().id) && "a2".equals(oUpdated.get(1).getCenterLoc().id), "RegisteringRSU: a new registration replaces the RSU with the same port");

		ArrayList<RSUBoundingbox> oDup = new ArrayList(oList);
		oDup.add(oList.get(0)); // two entries for port 44444, which the old loop did not both remove
		assertTrue(RSUService.RegisteringRSU(location("a3", 44444), oDup, 20).size() == 2, "RegisteringRSU: every RSU with the same port is replaced");

		// a BSM task iterates over the list it was given while an RSU registers
		boolean bConcurrentChange = false;
		ArrayList<RSUBoundingbox> oShared = oList;
		try
		{
			int nPort = 50000;
			for (RSUBoundingbox oRsu : oShared)
				oList = RSUService.RegisteringRSU(location("c" + nPort, nPort++), oShared, 20);
		}
		catch (ConcurrentModificationException oEx)
		{
			bConcurrentChange = true;
		}
		assertTrue(!bConcurrentChange, "RegisteringRSU: registering while a BSM task iterates over the list does not break the iteration");
	}


	private static RSULocation location(String sId, int nPort)
	{
		RSULocation oLoc = new RSULocation();
		oLoc.id = sId;
		oLoc.latitude = 38.95;
		oLoc.longitude = -77.15;
		oLoc.v2xhub_port = nPort;
		return oLoc;
	}
}
