# Simple Network V2X MQTT Broker

This folder holds configuration and documentation to deploy a simple [mosquitto](https://github.com/eclipse-mosquitto/mosquitto) Network V2X MQTT Broker.

## Creating passwd file

Using the command below you can create your own `passwd` file. This `passwd` file is 1 of the three authentication methods support bt the eclipse mosquitto MQTT broker. More information on supported authentication methods can be found under [authentication methods](https://mosquitto.org/documentation/authentication-methods/).

Running the commands below will prompt you to create a password and generate a `passwd` file that will have the password and username you selected. This file is read by the broker on startup using the `./mosquitto/config/mosquitto.conf`.

```bash
docker run --rm -it -v "$PWD/mosquitto/config/:/mosquitto/config" eclipse-mosquitto \
  mosquitto_passwd -c /mosquitto/config/mqtt_passwd your_username
```

## Creating self-signed certificates

> [!WARNING]
> Self signed certificates are only intended for testing purposes and should not be used for real-world deployments.

```bash
mkdir -p mosquitto/certs
cd mosquitto/certs

# 1. Generate CA private key and self-signed root certificate
openssl req -new -x509 -days 3650 -extensions v3_ca \
  -keyout ca.key -out ca.crt \
  -subj "/CN=MyMQTT-CA" -nodes

# 2. Generate Server private key
openssl genrsa -out server.key 2048

# 3. Generate Certificate Signing Request (CSR)
# Replace 'localhost' with your server's actual hostname or domain if connecting remotely
openssl req -new -out server.csr -key server.key \
  -subj "/CN=localhost"

# 4. Sign the Server CSR with your CA (includes SANs for modern TLS compliance)
openssl x509 -req -in server.csr -CA ca.crt -CAkey ca.key \
  -CAcreateserial -out server.crt -days 3650 \
  -extfile <(printf "subjectAltName=DNS:localhost,IP:127.0.0.1")

# Clean up temporary files
rm server.csr ca.srl
```

The commands above will generate self signed certificates. They require `openssl`. For instructions for installing [openssl](https://openssl-library.org/) please refer to the [GitHub repo](https://github.com/openssl/openssl).

## Permissions

When running the broker for the first time you may encounter permissions issues both with the `passwd` and the `/mosquitto/log` directory. For the `passwd file simply run the following command to make mosquitto container's user id (UID 1883) the owner of the password file. The same can be done for the log directory.

```bash
sudo chown 1883:1883 mosquitto/config/mqtt_passwd
sudo chown 1883:1883 mosquitto/log
```

> [!WARNING]
> Modifying the `passwd` file permissions will result in the following warning and may break in newer versions of the broker. "Warning: File /run/secrets/mqtt_passwd has world readable permissions. Future versions will refuse to load this file. To fix this, use chmod 0700 /run/secrets/mqtt_passwd."


## Connecting as a Client

Below I have include example code with the [paho.mqtt.cpp](https://github.com/eclipse-paho/paho.mqtt.cpp) library.

### Install Dependencies

```bash
sudo apt install -y libssl-dev libpaho-mqtt-dev libpaho-mqttpp-dev
```

### Code

```cpp
#include <iostream>
#include <string>
#include <mqtt/async_client.h>
const std::string SERVER_ADDRESS { "ssl://localhost:8883" };
const std::string CLIENT_ID      { "cpp_secure_publisher" };
const std::string TOPIC          { "sensors/temperature" };
int main() {
    mqtt::async_client client(SERVER_ADDRESS, CLIENT_ID);
    // 1. Configure TLS/SSL options
    mqtt::ssl_options sslOpts;
    sslOpts.set_trust_store("/path/to/your/ca.crt"); // Path to ca.crt to trust self signed cert
    sslOpts.set_enable_server_cert_auth(true);
    // 2. Configure Connection & Authentication options
    mqtt::connect_options connOpts;
    connOpts.set_user_name("my_cpp_user");
    connOpts.set_password("your_password_here");
    connOpts.set_ssl(sslOpts);
    connOpts.set_clean_session(true);
    try {
        std::cout << "Connecting to the MQTT broker..." << std::endl;
        client.connect(connOpts)->wait();
        std::cout << "Connected securely!" << std::endl;
        // 3. Publish a message
        std::string payload = "22.5 C";
        auto msg = mqtt::make_message(TOPIC, payload);
        msg->set_qos(1);
        client.publish(msg)->wait();
        std::cout << "Message published: " << payload << std::endl;
        // 4. Disconnect
        client.disconnect()->wait();
        std::cout << "Disconnected." << std::endl;
    }
    catch (const mqtt::exception& exc) {
        std::cerr << "Error: " << exc.what() << std::endl;
        return 1;
    }
    return 0;

```

## Docker Compose

The simple Network V2X MQTT Broker is setup in the docker compose file in the root directory of this project. Below is some information about the docker compose deployment.

**Profile** : mqtt-network-v2x
**MQTT Image** : eclipse-mosquitto:2.1.4-alpine