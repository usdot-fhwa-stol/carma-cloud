## Develop CI/CD Processes
| DockerHub Image Build | 
|-----------------------|
 [![Build Workflows](https://github.com/usdot-fhwa-stol/carma-cloud/actions/workflows/dockerhub.yml/badge.svg?branch=develop)](https://github.com/usdot-fhwa-stol/carma-cloud/actions/workflows/dockerhub.yml) |
# CARMAcloud

## Documentation
CARMAcloud provides some of the infrastructure components for CARMA. It enables users to define geofences, rules of practice, replay storms to test weather-related rules of practice, as well as monitor CARMA-enabled vehicles and the messages and controls exchanged with them. Additional documentation can be found on the [Doxygen Source Code Documentation page](https://usdot-fhwa-stol.github.io/documentation/carma-cloud/).

## Deployment
CARMAcloud can be deployed on a Linux server. Ensure you have a properly configured git client and Java Development Kit (JDK 25) before executing the following commands (some paths may have to be updated depending on the version and installation of the JDK):

### Deploy using docker

`git clone https://github.com/usdot-fhwa-stol/carma-cloud.git carma-cloud`

#### Build Docker Image

`docker build -t usdotfhwastol/carma-cloud:develop .`

> If you encounter build errors related to downloading dependencies and your organization uses private Certificate Authorities (CA), TLS inspection, or a corporate VPN that intercepts HTTPS traffic, then consider [installing organizations perimeter certificates](perimeter-certs/README.md).

#### Set the admin password
The image has no built-in login. The admin user is created each time the container starts, using a password you provide in a file. If no password file is given, or the password does not meet the rules below, the container stops with an error. On each start the admin entry in `user.csv` is replaced and other accounts are kept, except the old default account `cc_admin`, which is removed. `user.csv` is readable by its owner only.

| Variable | Required | Description |
|----------|----------|-------------|
| `CC_ADMIN_PASSWORD_FILE` | Yes | Path, inside the container, to a file containing the admin password, for example a Docker secret. |
| `CC_ADMIN_USER` | No | Admin username. Defaults to `ccadmin`. |

The password must be at least 12 characters, must not be the same as the username, and must not be the old default password. `cc.ws.UserMgr` checks these rules for every user it creates, including users added later. Passing the password itself in an environment variable is not supported, because environment variables can be read with `docker inspect`.

With docker compose, write the password to `secrets/cc_admin_password` (the `secrets` folder is ignored by git), or point `CC_ADMIN_SECRET_FILE` at another file. It is mounted as the `cc_admin_password` secret:

```
(umask 077; read -s -p "CARMA Cloud admin password: " PW && echo && printf '%s' "$PW" > secrets/cc_admin_password)
docker compose up -d
```

#### Configure Deployment
CARMA Cloud deployment uses [Apache tomcat](https://www.google.com/url?sa=t&source=web&rct=j&opi=89978449&url=https://github.com/apache/tomcat&ved=2ahUKEwiGn56ymbqNAxWaRjABHfdrDnEQFnoECB8QAQ&usg=AOvVaw2Z31SWX59FQXe9w1LWPGRv) for its web server. The configuration files for the server are built into the image and allow for accessing the web-ui through the configured url `carma-cloud:8080`.

When deploying on the cloud, the following files need to be updated in order to make the service accessible on a remote client:
1. server.xml: Tomcat's primary configuration file that defines the server structure, connectors etc.
2. web.xml: Application Deployment Descriptor for CARMAcloud that configures various servlets for traffic management, user authentication, simulation control, and RSU (Roadside Unit) communication. The file defines servlet mappings, initialization parameters, and load order for the CARMA cloud platform components.
3. Additionally when hosting the file on a remote domain the urls included in the frontend map loader need to be updated to point to the server url.
For example [http://carma-cloud:8080](https://github.com/usdot-fhwa-stol/carma-cloud/blob/934de0985abe27275dfc61792132e62b2484b368/web/mapbox/sourcelayers.json#L4) would need to be updated to https://www.carma-cloud.com

The updated files can be exposed to the docker container through volumes defined in docker compose.


### Deploy from source
```
#!/bin/bash
# java and javac must be executable from the command line

# update and get required packages
sudo apt-get update
sudo apt-get install pkg-config sqlite3 libsqlite3-dev iptables

# download, compile, and install proj needed to process XODR files
cd /tmp
wget https://download.osgeo.org/proj/proj-6.1.1.tar.gz
tar -xzf proj-6.1.1.tar.gz
mv proj-6.1.1 proj
cd proj
./configure
make
sudo make install
rm -rf proj
rm -f proj-6.1.1.tar.gz

# get Apache Tomcat
cd /tmp
wget https://archive.apache.org/dist/tomcat/tomcat-9/v9.0.34/bin/apache-tomcat-9.0.34.tar.gz
tar -xzf apache-tomcat-9.0.34.tar.gz
mv apache-tomcat-9.0.34 tomcat
rm -rf tomcat/webapps/ROOT
rm -rf tomcat/webapps/docs
rm -rf tomcat/webapps/examples
rm -rf tomcat/webapps/host-manager
rm -rf tomcat/webapps/manager
rm -f apache-tomcat-9.0.34.tar.gz

# get source code and compile
git clone https://github.com/usdot-fhwa-stol/carma-cloud.git carma-cloud
mkdir -p tomcat/webapps/carmacloud/ROOT/WEB-INF/classes
find ./carma-cloud/src -name "*.java" > sources.txt
javac -cp "tomcat/lib/servlet-api.jar:carma-cloud/lib/*" -d tomcat/webapps/carmacloud/ROOT/WEB-INF/classes @sources.txt
rm -f sources.txt

# configure webapp
chmod 755 carma-cloud/*.sh
mv carma-cloud/iptables.sh tomcat
mv carma-cloud/end_cc.sh tomcat
mv carma-cloud/start_cc.sh tomcat
mkdir -p tomcat/work/carmacloud/xodr
mkdir -p tomcat/work/carmacloud/validate/xodr
mv carma-cloud/web/WEB-INF/web.xml tomcat/webapps/carmacloud/ROOT/WEB-INF/
mv carma-cloud/web/WEB-INF/log4j2.properties tomcat/webapps/carmacloud/ROOT/WEB-INF/classes/
mv -n carma-cloud/web/* tomcat/webapps/carmacloud/ROOT/
sudo mv carma-cloud/lib/libcs2cswrapper.so /usr/lib/
mv carma-cloud/lib tomcat/webapps/carmacloud/ROOT/WEB-INF/
touch tomcat/webapps/carmacloud/event.csv
mv carma-cloud/osmbin/rop.csv tomcat/webapps/carmacloud/
mv carma-cloud/osmbin/storm.csv tomcat/webapps/carmacloud/
mv carma-cloud/osmbin/units.csv tomcat/webapps/carmacloud/
gunzip carma-cloud/osmbin/*.gz
mv carma-cloud/osmbin tomcat/webapps/carmacloud/
# create the admin user; you will be prompted for its password
read -s -p "CARMA Cloud admin password: " PW && echo && printf '%s\n' "$PW" | java -cp tomcat/webapps/carmacloud/ROOT/WEB-INF/classes/:tomcat/lib/servlet-api.jar cc.ws.UserMgr ccadmin > tomcat/webapps/carmacloud/user.csv && unset PW
rm -rf carma-cloud

# configure network and set privileges
sed -i '/<\/Engine>/ i \ \ \ \ \  <Host name="carmacloud" appBase="webapps/carmacloud" unpackWARs="false" autoDeploy="false">\n      </Host>' tomcat/conf/server.xml
echo -e '127.0.0.1\tcarmacloud' | sudo tee -a /etc/hosts
sudo groupadd tomcat
sudo useradd -g tomcat -m tomcat
chmod g+r tomcat/conf/*
chmod -R o-rwx tomcat/webapps/*
sudo chown -R root:tomcat tomcat
sudo chown -R tomcat:tomcat tomcat/logs
sudo chown -R tomcat:tomcat tomcat/temp
sudo chown -R tomcat:tomcat tomcat/work
sudo mv tomcat /opt/

# the iptables script is needed to redirect ports 80 and 443 to 8080 and 8443
# and is only necessary to execute once when the machine is restarted
# sudo /opt/tomcat/iptables.sh

# these commands are needed when the v2xhub is using SSH tunneling
# echo -e '127.0.0.1\ttcmreplyhost' | sudo tee -a /etc/hosts
# sudo groupadd v2xhub
# sudo useradd -g v2xhub -m v2xhub

# start tomcat using /opt/tomcat/start_cc.sh
# stop tomcat using /opt/tomcat/end_cc.sh
```
These commands will download the CARMAcloud source code from github, necessary dependencies, and the tomcat webserver. Changes to the tomcat version might be necessary if version 9.0.34 is no longer available on the Apache mirror. You can also download tomcat directly from the tomcat website. Tomcat cannot bind the port 80 when ran as the tomcat user, so iptables is used to redirect port 80 to 8080. Next the java code will be compiled and the .class files will be placed in the correct directory. Tomcat's server.xml file will have the carmacloud host entry inserted in the correct location. Carmacloud will be added to the /etc/hosts file. The java command that runs cc.ws.UserMgr will create the ccadmin user for the system with the password you enter at the prompt. There is no default password. Groups and users for tomcat and v2xhub will be created.
## Configuration
The Tomcat webserver must be configured to run on the deployment server. Click [here](https://tomcat.apache.org/tomcat-9.0-doc/index.html) to find the documentation for Tomcat. There are many configuration items to considered but two that must be addressed for any deployment of the system are adding the domain name and SSL Certificate to the server.xml file. Proper security measures dealing with file permissions should be taken as well. According to Tomcat's [documentation](https://tomcat.apache.org/tomcat-9.0-doc/security-howto.html#System_Properties) a tomcat user and group should be created in the operating system. The standard configuration for file permissions is to have all Tomcat files owned by root with group tomcat. Owner should have read/write permissions, group should have read permission, and world has no permissions. The exceptions are the logs, temp and work directory that are owned by the tomcat user rather than root. Additional users can be added to CARMAcloud by running the following command, replacing <username> with the desired user name and entering the password at the prompt (in the Docker image, use `/opt/jdk/bin/java` instead of `java`). Users added this way are kept when the container restarts. `user.csv` is not on a volume, so they are lost if the container is removed and created again (for example with `docker compose down`):
```
read -s -p "Password: " PW && echo && printf '%s\n' "$PW" | java -cp /opt/tomcat/webapps/carmacloud/ROOT/WEB-INF/classes/:/opt/tomcat/lib/servlet-api.jar cc.ws.UserMgr <username> >> /opt/tomcat/webapps/carmacloud/user.csv && unset PW
```
Additionally, you will need to generate an [access token](https://account.mapbox.com/access-tokens/) from Mapbox, and replace the text \<your access token goes here\> with your access token in the /opt/tomcat/webapps/carmacloud/ROOT/script/map.js file. The domain names in /opt/tomcat/webapps/ROOT/mapbox/sourcelayers.json and /opt/tomcat/webapps/ROOT/mapbox/validatexodr_sourcelayers.json files must be updated to match the domain name the Mapbox access token is associated with. File paths may need to be updated in web.xml for the servlets which describe where to find and save data files for CARMACloud. XODR files to be processed must be placed into the /opt/tomcat/work/carmacloud/xodr folder before starting the system. To easily navigate around XODR generated traffic control sets, add shortcut center coordinates to the /opt/tomcat/webapps/carmacloud/ROOT/mapbox/jumpto.json object in the format \"label\": [lon, lat]. Once everything is configured for the deployment, convenience scripts have been included to start and stop Tomcat which can be ran with the following commands:
```
/opt/tomcat/start_cc.sh
/opt/tomcat/end_cc.sh
```

### Bounds File for IHP2 Speed Harmonization
This file allows the configuration of subsegments to be used for the IHP2 Speed Harmonization algorithm. The file consists of sections separated by a blank line. Each section has n number of lines. Each line describes a rectangular polygon that represents one subsegment for the algorithm. The first polygon of each section is the furthest downstream subsegment of a path along a road. Polygons must be defined by four points such that all lanes in a single direction of travel are encompassed by the polygon. The first point needs to be at the beginning of the subsegment, in regards to direction of travel, closest to the left edge of the lanes. The second point then follows the direction of travel to the end of the subsegment’s left edge. The third point is at the end of the subsegment’s right edge. The fourth point is at the beginning of the subsegment’s left edge. Arranging the points in this order should result in an open polygon with a clockwise order of points. The maxspeed traffic controls generated by the algorithm will have the geometries of these polygons.
Example:

> x<sub>0</sub><sub>0</sub>,y<sub>0</sub><sub>0</sub>,x<sub>0</sub><sub>1</sub>,y<sub>0</sub><sub>1</sub>,x<sub>0</sub><sub>2</sub>,y<sub>0</sub><sub>2</sub>,x<sub>0</sub><sub>3</sub>,y<sub>0</sub><sub>3</sub> // furthest downstream subsegment of path 0
> x<sub>1</sub><sub>0</sub>,y<sub>1</sub><sub>0</sub>,x<sub>1</sub><sub>1</sub>,y<sub>1</sub><sub>1</sub>,x<sub>1</sub><sub>2</sub>,y<sub>1</sub><sub>2</sub>,x<sub>1</sub><sub>3</sub>,y<sub>1</sub><sub>3</sub>
> ...
> x<sub>(n-2)</sub><sub>0</sub>,y<sub>(n-2)</sub><sub>0</sub>,x<sub>(n-2)</sub><sub>1</sub>,y<sub>(n-2)</sub><sub>1</sub>,x<sub>(n-2)</sub><sub>2</sub>,y<sub>(n-2)</sub><sub>2</sub>,x<sub>(n-2)</sub><sub>3</sub>,y<sub>(n-2)</sub><sub>3</sub>
> x<sub>(n-1)</sub><sub>0</sub>,y<sub>(n-1)</sub><sub>0</sub>,x<sub>(n-1)</sub><sub>1</sub>,y<sub>(n-1)</sub><sub>1</sub>,x<sub>(n-1)</sub><sub>2</sub>,y<sub>(n-1)</sub><sub>2</sub>,x<sub>(n-1)</sub><sub>3</sub>,y<sub>(n-1)</sub><sub>3</sub>
> <br>
> x<sub>0</sub><sub>0</sub>,y<sub>0</sub><sub>0</sub>,x<sub>0</sub><sub>1</sub>,y<sub>0</sub><sub>1</sub>,x<sub>0</sub><sub>2</sub>,y<sub>0</sub><sub>2</sub>,x<sub>0</sub><sub>3</sub>,y<sub>0</sub><sub>3</sub> // furthest downstream subsegment of path 1
> x<sub>1</sub><sub>0</sub>,y<sub>1</sub><sub>0</sub>,x<sub>1</sub><sub>1</sub>,y<sub>1</sub><sub>1</sub>,x<sub>1</sub><sub>2</sub>,y<sub>1</sub><sub>2</sub>,x<sub>1</sub><sub>3</sub>,y<sub>1</sub><sub>3</sub>
> ...
> x<sub>(n-2)</sub><sub>0</sub>,y<sub>(n-2)</sub><sub>0</sub>,x<sub>(n-2)</sub><sub>1</sub>,y<sub>(n-2)</sub><sub>1</sub>,x<sub>(n-2)</sub><sub>2</sub>,y<sub>(n-2)</sub><sub>2</sub>,x<sub>(n-2)</sub><sub>3</sub>,y<sub>(n-2)</sub><sub>3</sub>
> x<sub>(n-1)</sub><sub>0</sub>,y<sub>(n-1)</sub><sub>0</sub>,x<sub>(n-1)</sub><sub>1</sub>,y<sub>(n-1)</sub><sub>1</sub>,x<sub>(n-1)</sub><sub>2</sub>,y<sub>(n-1)</sub><sub>2</sub>,x<sub>(n-1)</sub><sub>3</sub>,y<sub>(n-1)</sub><sub>3</sub>

## Testing Considerations

Upon startup, CARMA Cloud automatically creates traffic controls for later sending to CARMA platform by reading XML OpenDrive files placed in its XODR work folder, e.g. <tomcat_home>/work/xodr. This can result in thousands of traffic controls that are mostly uninteresting for testing purposes. The cc.util.FilterControls command-line application accepts a list of traffic control identifiers, and creates a much smaller and more manageable subset of traffic controls that can be saved along with their respective testing scenarios.

After CARMA Cloud has been started for the first time in a testing scenario, XODR files will have been processed, and the tester can login to CARMA Cloud to add traffic controls for his testing needs. Executing an ls -lrt in the traffic controls folder, typically <tomcat_home>/work/carmacloud/traf_ctrls, will put the newly created traffic controls at the bottom of the list. The hexadecimal encoded text for the 16-byte traffic control ids to be kept can then be derived from three levels of folder paths and the traffic control filename.

The FilterControls application takes the source work folder name, the destination work folder name, and a space-separated list of at least one 16-byte hexadecimal encoded text traffic control id.
```
<java_home>/bin/java -cp <path_to_carmacloud_classes>:<path_to_carmacloud_lib>/keccakj.jar cc.util.FilterControls <source_path> <destination_path> <id1> <id2> ... <idN>
```
For example:
```
<java_home>/bin/java -cp <path_to_carmacloud_classes>:<path_to_carmacloud_lib>/keccakj.jar cc.util.FilterControls <tomcat_home>/work/carmacloud <tomcat_home>/work/filtered 00109ab6d542f12ca8942b436c9c9d8d
```
FilterControls creates the destination folder structure containing geolanes, linearcs, td, and traf_ctrls subfolders. The filtered traffic control files can then be saved with the appropriate testing scenarios. Both the td and traf_ctrls folders should always contain at least one file, and it is also normal under some circumstances that the geolanes and linearcs folders may contain no files.

## Contribution
Welcome to the CARMA contributing guide. Please read this guide to learn about our development process, how to propose pull requests and improvements, and how to build and test your changes to this project. [CARMA Contributing Guide](Contributing.md)

## Code of Conduct
Please read our [CARMA Code of Conduct](Code_of_Conduct.md) which outlines our expectations for participants within the CARMA community, as well as steps to reporting unacceptable behavior. We are committed to providing a welcoming and inspiring community for all and expect our code of conduct to be honored. Anyone who violates this code of conduct may be banned from the community.

## Attribution
The development team would like to acknowledge the people who have made direct contributions to the design and code in this repository. [CARMA Attribution](ATTRIBUTION.md)

## License
By contributing to the Federal Highway Administration (FHWA) Connected Automated Research Mobility Applications (CARMA), you agree that your contributions will be licensed under its Apache License 2.0 license. [CARMA License](<docs/License.md>)

## Contact
Please click on the CARMA logo below to visit the Federal Highway Adminstration(FHWA) CARMA website. For more information, contact CAVSupportServices@dot.gov.

[![CARMA Image](docs/images/CARMA_icon2.png)](https://highways.dot.gov/research/research-programs/operations/CARMA)
