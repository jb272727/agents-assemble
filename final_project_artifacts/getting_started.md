Getting Started with Agents Assemble
Completion requirements
This page provides some information to help you get started.

Running the simulation
These instructions assume that you have downloaded and extracted the binary release of the platform, and that you are starting inside the top-level directory.

Start the server and monitor (note, the command below runs the monitor on port 8000):
cd server
java -jar server-2022-1.1-jar-with-dependencies.jar --monitor 8000
Choose the conf/SampleConfig.json configuration
Open another terminal window and start an agent team:
cd javaagents
java -jar javaagents-2022-1.1-jar-with-dependencies.jar
or
java -ea -classpath javaagents-2019-1.0-jar-with-dependencies.jar massim.javaagents.Main
Select the conf/BasicAgents configuration
Switch back the the terminal window where you started the server, and press Enter
This will run a single agent team named A which performs very rudimentary actions. The other team will not be connected. To play two simple teams against each other, create an additional configuration for a team B.


Compiling the Source
The project uses Maven, a tool that helps build and manage a large Java project. Here are a few useful resources for background:
Maven in 5 Minutes
Introduction to the Maven Build Lifecycle
You can compile the project and create the jars with a single command (this must be run from the top-level directory of the project, i.e., the one that has the pom.xml file):
mvn clean install
If the class that contains your agent's main method is something other than massim.javaagents.Main, you will probably want to change change the <mainClass> entry in javaagents/pom.xml
Uploading Files to Your Tournament Machine
Get the machine's IP address, using "ip a" (these machines cannot be accessed by hostname)
If off campus, log in to the VPN
Use SCP or SFTP to connect to the machine's IP address
Log in using the CSEUser account and your password
Transfer your files
Last modified: Monday, November 30, 2026, 10:09 AM



https://github.com/agentcontest/massim_2022