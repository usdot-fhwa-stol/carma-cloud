package cc.ctrl;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;


/**
 * Tests that traffic control requests are checked against the field ranges
 * in cc_traffic_control_messages_asn1.txt before they are processed.
 */
public final class TcmReqParserTest
{
	public static final String REQID = "0123456789ABCDEF";
	private static final String OFFSETS = offsets(200, 0, 200, 100, 0, 100);


	public static String offsets(int... nXYs)
	{
		StringBuilder sBuf = new StringBuilder("<offsets>");
		for (int nIndex = 0; nIndex < nXYs.length; nIndex += 2)
			sBuf.append("<OffsetPoint><deltax>").append(nXYs[nIndex]).append("</deltax><deltay>").append(nXYs[nIndex + 1]).append("</deltay></OffsetPoint>");
		return sBuf.append("</offsets>").toString();
	}


	public static String bounds(String sLon, String sLat, String sOffsets)
	{
		return "<TrafficControlBounds><oldest>0</oldest>"
			+ (sLon == null ? "" : "<reflon>" + sLon + "</reflon>")
			+ (sLat == null ? "" : "<reflat>" + sLat + "</reflat>")
			+ sOffsets + "</TrafficControlBounds>";
	}


	public static String bounds()
	{
		return bounds("-771500000", "389500000", OFFSETS);
	}


	/**
	 * Builds a version 1.0 request.
	 *
	 * @param sAttributes attributes of the TrafficControlRequest element
	 * @param sReqId reqid, or null to leave it out
	 * @param sScale scale
	 * @param sBounds bounds elements, or null to leave bounds out
	 */
	public static String tcr(String sAttributes, String sReqId, String sScale, String sBounds)
	{
		return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><TrafficControlRequest " + sAttributes + "><tcrV01>"
			+ (sReqId == null ? "" : "<reqid>" + sReqId + "</reqid>")
			+ "<reqseq>7</reqseq><scale>" + sScale + "</scale>"
			+ (sBounds == null ? "" : "<bounds>" + sBounds + "</bounds>")
			+ "</tcrV01></TrafficControlRequest>";
	}


	private static TcmReq parse(TcmReqParser oParser, String sXml)
		throws Exception
	{
		return oParser.parseRequest(new ByteArrayInputStream(sXml.getBytes(StandardCharsets.UTF_8)));
	}


	/**
	 * @return the error message, or null if the request was accepted
	 */
	private static String error(String sXml)
	{
		try
		{
			parse(new TcmReqParser(), sXml);
			return null;
		}
		catch (Exception oEx)
		{
			return String.valueOf(oEx.getMessage());
		}
	}


	@Test
	void valid()
		throws Exception
	{
		TcmReqParser oParser = new TcmReqParser();
		TcmReq oReq = parse(oParser, tcr("port=\"5000\" list=\"true\"", REQID, "0", bounds()));
		assertTrue(REQID.equals(oReq.m_sReqId) && oReq.m_nReqSeq == 7 && oReq.m_nScale == 0 && "1.0".equals(oReq.m_sVersion)
			&& oReq.m_oBounds.size() == 1 && oReq.m_oBounds.get(0).m_nCorners[0] == -771500000 && oReq.m_oBounds.get(0).m_nCorners[1] == 389500000
			&& oParser.m_nPort == 5000 && oParser.m_bList, "TcmReqParser: a valid request is parsed");

		StringBuilder sBounds = new StringBuilder();
		for (int nIndex = 0; nIndex < TcmReqParser.MAX_BOUNDS; nIndex++)
			sBounds.append(bounds());
		assertTrue(parse(new TcmReqParser(), tcr("", REQID, "0", sBounds.toString())).m_oBounds.size() == 63, "TcmReqParser: 63 bounds are accepted");
		assertTrue(error(tcr("", REQID, "3", bounds("1800000000", "-900000000", offsets(32767, -32768, 32767, 32767, -32768, 32767)))) == null, "TcmReqParser: the largest scale and offsets are accepted");

		String sOld = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><TrafficControlRequest port=\"5001\"><reqid>abc</reqid><reqseq>1</reqseq><scale>-1</scale><bounds><oldest>0</oldest><reflon>-771500000</reflon><reflat>389500000</reflat>" + OFFSETS + "</bounds></TrafficControlRequest>";
		TcmReqParser oParser2 = new TcmReqParser2();
		TcmReq oOld = parse(oParser2, sOld);
		assertTrue("abc".equals(oOld.m_sReqId) && "0.1".equals(oOld.m_sVersion) && oOld.m_nScale == -1 && oOld.m_oBounds.size() == 1 && oParser2.m_nPort == 5001, "TcmReqParser2: a valid version 0.1 request is parsed");

		boolean bThrown = false;
		try
		{
			parse(new TcmReqParser2(), sOld.replace("<scale>-1</scale>", "<scale>9</scale>"));
		}
		catch (Exception oEx)
		{
			bThrown = oEx.getMessage().contains("scale");
		}
		assertTrue(bThrown, "TcmReqParser2: uses the same field checks");
	}


	@Test
	void invalid()
	{
		StringBuilder s64 = new StringBuilder();
		for (int nIndex = 0; nIndex <= TcmReqParser.MAX_BOUNDS; nIndex++)
			s64.append(bounds());
		String[][] sCases = new String[][]
		{
			{"scale 4", tcr("", REQID, "4", bounds()), "scale must be"},
			{"scale -4", tcr("", REQID, "-4", bounds()), "scale must be"},
			{"deltax 32768", tcr("", REQID, "0", bounds("-771500000", "389500000", offsets(32768, 0, 1, 1, 0, 1))), "deltax must be"},
			{"deltay -32769", tcr("", REQID, "0", bounds("-771500000", "389500000", offsets(1, -32769, 1, 1, 0, 1))), "deltay must be"},
			{"2 offsets", tcr("", REQID, "0", bounds("-771500000", "389500000", offsets(1, 0, 1, 1))), "exactly 3 offsets"},
			{"4 offsets", tcr("", REQID, "0", bounds("-771500000", "389500000", offsets(1, 0, 1, 1, 0, 1, 2, 2))), "one of the 3 offsets"},
			{"64 bounds", tcr("", REQID, "0", s64.toString()), "at most 63 bounds"},
			{"no bounds", tcr("", REQID, "0", null), "at least one bounds"},
			{"empty bounds", tcr("", REQID, "0", ""), "at least one bounds"},
			{"no reflat", tcr("", REQID, "0", bounds("-771500000", null, OFFSETS)), "reflat and reflon"},
			{"no reflon", tcr("", REQID, "0", bounds(null, "389500000", OFFSETS)), "reflat and reflon"},
			{"reflat 900000001 (unavailable)", tcr("", REQID, "0", bounds("-771500000", "900000001", OFFSETS)), "reflat must be"},
			{"reflon 1800000001 (unavailable)", tcr("", REQID, "0", bounds("1800000001", "389500000", OFFSETS)), "reflon must be"},
			{"reflon not a number", tcr("", REQID, "0", bounds("west", "389500000", OFFSETS)), "reflon must be"},
			{"no reqid", tcr("", null, "0", bounds()), "reqid is required"},
			{"reqid that is not hexadecimal", tcr("", "xyz", "0", bounds()), "reqid must be"},
			{"reqid with markup", tcr("", "&lt;b&gt;1&lt;/b&gt;", "0", bounds()), "reqid must be"},
			{"reqid with 17 digits", tcr("", REQID + "0", "0", bounds()), "reqid must be"},
			{"reqseq 256", tcr("", REQID, "0", bounds()).replace("<reqseq>7<", "<reqseq>256<"), "reqseq must be"},
			{"oldest -1", tcr("", REQID, "0", bounds()).replace("<oldest>0<", "<oldest>-1<"), "oldest must be"},
			{"port 0", tcr("port=\"0\"", REQID, "0", bounds()), "port must be"},
			{"port 70000", tcr("port=\"70000\"", REQID, "0", bounds()), "port must be"},
			{"port that is not a number", tcr("port=\"http\"", REQID, "0", bounds()), "port must be"},
			{"offsets outside a bounds", tcr("", REQID, "0", bounds()).replace("<bounds>", "<bounds>" + offsets(1, 1)), "deltax must be one of the 3 offsets"},
			{"malformed XML", "<TrafficControlRequest><tcrV01>", "XML document structures must start and end"},
		};
		for (String[] sCase : sCases)
		{
			String sError = error(sCase[1]);
			assertTrue(sError != null && sError.contains(sCase[2]), "TcmReqParser: " + sCase[0] + " is refused (" + sError + ")");
		}
	}


	@Test
	void splitText()
		throws Exception
	{
		// the parser reports the text around a character reference in separate calls
		TcmReq oReq = parse(new TcmReqParser(), tcr("port=\"50&#48;0\"", "0123&#52;56789ABCDEF", "0", bounds("-7715&#48;0000", "389500000", OFFSETS)).replace("<reqseq>7<", "<reqseq>1&#50;<"));
		assertTrue(oReq.m_nReqSeq == 12 && REQID.equals(oReq.m_sReqId) && oReq.m_oBounds.get(0).m_nCorners[0] == -771500000, "TcmReqParser: text around character references is joined");
	}


	@Test
	void xxe()
		throws Exception
	{
		Path oSecret = Files.createTempFile("xxe", ".txt");
		try
		{
			Files.write(oSecret, "TOPSECRET".getBytes(StandardCharsets.UTF_8));
			String sXml = tcr("", "&x;", "0", bounds()).replace("<?xml version=\"1.0\" encoding=\"UTF-8\"?>", "<?xml version=\"1.0\"?><!DOCTYPE r [<!ENTITY x SYSTEM \"" + oSecret.toUri() + "\">]>");
			String sError = error(sXml);
			assertTrue(sError != null && sError.contains("DOCTYPE"), "TcmReqParser: a DOCTYPE with an external entity is refused (" + sError + ")");
		}
		finally
		{
			Files.deleteIfExists(oSecret);
		}
	}
}
