package cc.rsu;

import cc.test.TestUtil;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;


/**
 * Tests that the RSU registration and BSM request parsers refuse DOCTYPE
 * declarations and read the whole text of each element.
 */
public final class RsuInputTest
{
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


	/**
	 * SAX may deliver the text of one element in several characters calls.
	 */
	@Test
	void splitText()
		throws Exception
	{
		RSULocationParser oRsu = new RSULocationParser();
		oRsu.rsu_loc = new RSULocation();
		oRsu.startElement("", "", "RSULocationRequest", null);
		oRsu.startElement("", "", "latitude", null);
		oRsu.characters("3895".toCharArray(), 0, 4);
		oRsu.characters("000000".toCharArray(), 0, 6);
		oRsu.endElement("", "", "latitude");
		assertTrue(oRsu.rsu_loc.latitude == 38.95, "RSULocationParser: text split over two characters calls is joined (3895000000, not 000000)");

		// the parser reports the text around a character reference in separate calls
		RSULocation oLoc = parseRsu(new RSULocationParser(), rsu("rsu-&#49;", "3895&#48;00000", "-7715000000", "44444"));
		assertTrue(oLoc != null && oLoc.latitude == 38.95 && "rsu-1".equals(oLoc.id), "RSULocationParser: text around character references is joined");

		BSMRequest oReq = parseBsm(new BSMRequestParser(), bsm("0014&#50;a", "<point><latitude>38950&#48;000</latitude><longitude>-771500000</longitude></point>", "44444"));
		assertTrue(oReq != null && "00142a".equals(oReq.getId()) && oReq.getRoute().get(0).getLatitude() == 38.95, "BSMRequestParser: text around character references is joined");

		RSULocation oSpaced = parseRsu(new RSULocationParser(), "<RSULocationRequest>\n  <id>rsu-1</id>\n  <latitude>3895000000</latitude>\n  <longitude>-7715000000</longitude>\n  <v2xhubPort>44444</v2xhubPort>\n</RSULocationRequest>");
		assertTrue(oSpaced != null && oSpaced.latitude == 38.95 && "rsu-1".equals(oSpaced.id), "RSULocationParser: whitespace between elements does not reach the values");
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

			RSULocation[] oLoc = new RSULocation[1];
			String sErr = TestUtil.captureErr(() -> oLoc[0] = parseRsu(new RSULocationParser(), rsu("&x;", "1", "1", "44444").replace("<?xml version=\"1.0\" encoding=\"UTF-8\"?>", sDoctype)));
			assertTrue(oLoc[0] == null && sErr.contains("DOCTYPE"), "RSULocationParser: a DOCTYPE with an external entity is refused");

			BSMRequest[] oReq = new BSMRequest[1];
			sErr = TestUtil.captureErr(() -> oReq[0] = parseBsm(new BSMRequestParser(), sDoctype + "<BSMRequest><id>&x;</id><route>" + POINT + "</route></BSMRequest>"));
			assertTrue(oReq[0] == null && sErr.contains("DOCTYPE"), "BSMRequestParser: a DOCTYPE with an external entity is refused");

			String sLaughs = "<?xml version=\"1.0\"?><!DOCTYPE r [<!ENTITY a \"aaaaaaaaaa\"><!ENTITY b \"&a;&a;&a;&a;&a;&a;&a;&a;&a;&a;\">]>";
			sErr = TestUtil.captureErr(() -> oReq[0] = parseBsm(new BSMRequestParser(), sLaughs + "<BSMRequest><id>&b;</id></BSMRequest>"));
			assertTrue(oReq[0] == null && sErr.contains("DOCTYPE"), "BSMRequestParser: a DOCTYPE with nested internal entities is refused");
		}
		finally
		{
			Files.deleteIfExists(oSecret);
		}
	}
}
