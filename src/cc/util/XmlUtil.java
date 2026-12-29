package cc.util;

import javax.xml.XMLConstants;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.SAXException;
import org.xml.sax.XMLReader;


/**
 * Creates XML readers that are safe to use on documents from outside the
 * system.
 */
public final class XmlUtil
{
	private XmlUtil()
	{
	}


	/**
	 * Creates an XMLReader that rejects documents containing a DOCTYPE
	 * declaration. Without a DOCTYPE a document cannot define entities, so it
	 * cannot include files or URLs (XXE) or expand nested entities until memory
	 * runs out ("billion laughs").
	 *
	 * @return a new XMLReader
	 * @throws ParserConfigurationException if the parser cannot be configured
	 * @throws SAXException if a feature is not supported
	 */
	public static XMLReader newXmlReader()
	   throws ParserConfigurationException, SAXException
	{
		SAXParserFactory oFactory = SAXParserFactory.newInstance();
		oFactory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
		oFactory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
		oFactory.setFeature("http://xml.org/sax/features/external-general-entities", false);
		oFactory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
		oFactory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
		oFactory.setXIncludeAware(false);
		return oFactory.newSAXParser().getXMLReader();
	}
}
