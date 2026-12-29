package cc.util;

import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.XMLReader;
import org.xml.sax.helpers.DefaultHandler;
import static org.junit.jupiter.api.Assertions.assertTrue;


/**
 * Tests that the XML reader shared by all parsers refuses documents with a
 * DOCTYPE, so they cannot define entities.
 */
public final class XmlUtilTest
{
	@Test
	void refusesDoctypes()
		throws Exception
	{
		XMLReader iReader = XmlUtil.newXmlReader();
		assertTrue(iReader.getFeature("http://apache.org/xml/features/disallow-doctype-decl"), "newXmlReader: DOCTYPE declarations are disallowed");
		assertTrue(!iReader.getFeature("http://xml.org/sax/features/external-general-entities")
			&& !iReader.getFeature("http://xml.org/sax/features/external-parameter-entities"), "newXmlReader: external entities are turned off");

		assertTrue("hello".equals(parse("<a><b>hello</b></a>")), "newXmlReader: a document without a DOCTYPE is read");

		Path oSecret = Files.createTempFile("xxe", ".txt");
		try
		{
			Files.write(oSecret, "TOPSECRET".getBytes(StandardCharsets.UTF_8));
			String sText = parse("<?xml version=\"1.0\"?><!DOCTYPE a [<!ENTITY x SYSTEM \"" + oSecret.toUri() + "\">]><a><b>&x;</b></a>");
			assertTrue(sText.contains("DOCTYPE") && !sText.contains("TOPSECRET"), "newXmlReader: a DOCTYPE with an external file entity is refused (" + sText + ")");
		}
		finally
		{
			Files.deleteIfExists(oSecret);
		}
		String sText = parse("<?xml version=\"1.0\"?><!DOCTYPE a [<!ENTITY x SYSTEM \"http://127.0.0.1:1/x\">]><a><b>&x;</b></a>");
		assertTrue(sText.contains("DOCTYPE"), "newXmlReader: a DOCTYPE with a URL entity is refused (" + sText + ")");
		sText = parse("<?xml version=\"1.0\"?><!DOCTYPE a [<!ENTITY a \"aaaaaaaaaa\"><!ENTITY b \"&a;&a;&a;&a;&a;&a;&a;&a;&a;&a;\">]><a><b>&b;</b></a>");
		assertTrue(sText.contains("DOCTYPE"), "newXmlReader: a DOCTYPE with nested internal entities is refused (" + sText + ")");
	}


	/**
	 * Parses a document with a new reader.
	 *
	 * @return the text of the b element, or the error message if the document
	 * is refused
	 */
	private static String parse(String sXml)
		throws Exception
	{
		StringBuilder sText = new StringBuilder();
		XMLReader iReader = XmlUtil.newXmlReader();
		iReader.setErrorHandler(new DefaultHandler()); // no "[Fatal Error]" lines on stderr
		iReader.setContentHandler(new DefaultHandler()
		{
			private boolean m_bInB = false;


			@Override
			public void startElement(String sUri, String sLocalName, String sQname, Attributes iAtt)
			{
				m_bInB = sQname.equals("b");
			}


			@Override
			public void characters(char[] cBuf, int nPos, int nLen)
			{
				if (m_bInB)
					sText.append(cBuf, nPos, nLen);
			}
		});
		try
		{
			iReader.parse(new InputSource(new StringReader(sXml)));
			return sText.toString();
		}
		catch (Exception oEx)
		{
			return String.valueOf(oEx.getMessage());
		}
	}
}
