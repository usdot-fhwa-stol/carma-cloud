package cc.rsu;

import cc.util.HttpPost;
import java.io.IOException;
import java.net.MalformedURLException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.Callable;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/***
 * A task to forward BSM Hex to identified RSU
 */
public class HTTPClientTask implements Callable<Void> {
	private static final Logger LOGGER = LogManager.getLogger(HTTPClientTask.class);
	private static final int CONNECT_TIMEOUT_MS = 1000;
	// V2X Hub runs on the same host and the body is small, so a send that takes
	// longer has stalled and would hold a thread of the RSUServlet pool
	private static final int SEND_DEADLINE_MS = 5000;
	private List<RSUBoundingbox> identifiedRSUs;
	private BSMRequest bsmReq;

	public HTTPClientTask(List<RSUBoundingbox> identifiedRSUs, BSMRequest bsmReq) {
		this.identifiedRSUs = identifiedRSUs;
		this.bsmReq = bsmReq;
	}

	/***
	 * Forward BSM Hex to identified RSU
	 */
	@Override
	public Void call() throws Exception {
		for (RSUBoundingbox identifiedRSU : identifiedRSUs) {
			int port = identifiedRSU.getCenterLoc().v2xhub_port;
			try {
				LOGGER.info("Trying to send BSM Hex to V2xHub with port: " + port);
				// Id is BSM hex
				HttpPost.send(String.format("http://localhost:%d/bsmforward", port),
						bsmReq.getId().getBytes(StandardCharsets.US_ASCII), null, CONNECT_TIMEOUT_MS, SEND_DEADLINE_MS);
				LOGGER.info("FER-15: Successfully sent BSM Hex: " + bsmReq.getId() + " to V2xHub port: "
						+ port + "!\n");
			} catch (MalformedURLException e) {
				LOGGER.error("ERROR sending BSM Hex due to malformated URL!");
			} catch (IOException e) {
				LOGGER.error("ERROR sending BSM Hex! Error message: " + e.getMessage());
			}
		}
		return null;
	}

}
