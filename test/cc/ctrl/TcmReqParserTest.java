package cc.ctrl;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;


/**
 * Tests that the traffic control request parsers refuse DOCTYPE declarations
 * and read the whole text of each element.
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

		String sOld = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><TrafficControlRequest port=\"5001\"><reqid>abc</reqid><reqseq>1</reqseq><scale>-1</scale><bounds><oldest>0</oldest><reflon>-771500000</reflon><reflat>389500000</reflat>" + OFFSETS + "</bounds></TrafficControlRequest>";
		TcmReqParser oParser2 = new TcmReqParser2();
		TcmReq oOld = parse(oParser2, sOld);
		assertTrue("abc".equals(oOld.m_sReqId) && "0.1".equals(oOld.m_sVersion) && oOld.m_nScale == -1 && oOld.m_oBounds.size() == 1 && oParser2.m_nPort == 5001, "TcmReqParser2: a valid version 0.1 request is parsed");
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
