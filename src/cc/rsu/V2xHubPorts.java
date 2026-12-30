package cc.rsu;

import java.util.BitSet;

/**
 * The V2X Hub ports that RSUs may register with. CARMA Cloud forwards BSMs to
 * http://localhost:<port>/bsmforward, so only ports of real V2X Hubs may be
 * accepted. Any other local port, such as an SSH tunnel, must not be reachable.
 */
public final class V2xHubPorts {
	private static final int MAX_PORT = 65535;
	private final BitSet allowed = new BitSet(MAX_PORT + 1);

	/**
	 * @param portList comma separated ports and ranges, for example
	 *                 "44444,45000-45010". Null or empty allows no ports.
	 * @throws IllegalArgumentException if the list is not valid
	 */
	public V2xHubPorts(String portList) {
		if (portList == null || portList.trim().isEmpty()) {
			return;
		}
		for (String item : portList.split(",")) {
			if (item.trim().isEmpty()) {
				continue;
			}
			String[] range = item.trim().split("-", -1);
			if (range.length > 2) {
				throw new IllegalArgumentException("Invalid port range: " + item);
			}
			int first = parsePort(range[0]);
			int last = range.length == 2 ? parsePort(range[1]) : first;
			if (first < 0 || last < 0 || last < first) {
				throw new IllegalArgumentException("Invalid port or port range: " + item);
			}
			allowed.set(first, last + 1);
		}
	}

	/**
	 * @return true if no ports are allowed
	 */
	public boolean isEmpty() {
		return allowed.isEmpty();
	}

	/**
	 * @param port port to check
	 * @return true if the port is in the list
	 */
	public boolean isAllowed(int port) {
		return port >= 1 && port <= MAX_PORT && allowed.get(port);
	}

	/**
	 * @param port text to parse
	 * @return the port, or -1 if the text is not a number from 1 to 65535
	 */
	public static int parsePort(String port) {
		if (port == null) {
			return -1;
		}
		String digits = port.trim();
		if (digits.isEmpty() || digits.length() > 5) {
			return -1;
		}
		for (int i = 0; i < digits.length(); i++) {
			if (digits.charAt(i) < '0' || digits.charAt(i) > '9') {
				return -1;
			}
		}
		int value = Integer.parseInt(digits);
		return value >= 1 && value <= MAX_PORT ? value : -1;
	}

	@Override
	public String toString() {
		StringBuilder list = new StringBuilder();
		for (int first = allowed.nextSetBit(0); first >= 0; first = allowed.nextSetBit(first + 1)) {
			int last = allowed.nextClearBit(first) - 1;
			if (list.length() > 0) {
				list.append(',');
			}
			list.append(first);
			if (last > first) {
				list.append('-').append(last);
			}
			first = last;
		}
		return list.toString();
	}
}
