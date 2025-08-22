import com.cei.ComportUtilities;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.util.Properties;

public class Main {
    ComportUtilities cu;
    Properties properties = new Properties();
    PrintWriter pw;

    public static void main(String[] args) {
        Main main = new Main();
        main.runTests();
        System.exit(0);

    }

    void runTests() {
        try (InputStream input = Main.class.getClassLoader().getResourceAsStream("TestConfiguration.properties")) {
            if (input == null) {
                System.out.println("Sorry, unable to find config.properties");
                return;
            }
            pw=new PrintWriter("results.csv");
            properties.load(input);
            var comPort = properties.get("COM.PORT");
            cu = new ComportUtilities(comPort.toString());
            cu.init(false, properties.get("BAUD").toString());
            cu.sendCommand("wxr", "reset write descriptors", ComportUtilities.READY);
            cu.sendCommand("xrr", "reset read descriptors", ComportUtilities.READY);

            String protocols = properties.get("PROTOCOLS").toString();
            String[] protocolsArr = protocols.split(",");
            pw.println("PROTOCOL,MIXER,GAINS,HYSTERESIS,T6,RESULT");
            for (String protocol : protocolsArr) {
                cu.sendCommand("p" + protocol, "set protocol", ComportUtilities.READY);

                dbMixer("p" + protocol);
            }

           pw.close();
            cu.close();
            System.out.println("done");

        } catch (IOException ex) {
            ex.printStackTrace();
        }
    }

    void dbMixer(String header) {
        String mixer = properties.get("AMP.MIXER").toString();
        String[] mixerArr = mixer.split(",");
        for (String mix : mixerArr) {

            cu.sendCommand("aa" + mix, "set dbmixer", ComportUtilities.READY);
            setGain(header + ",aa" + mix);
        }
    }

    void setGain(String header) {
        String gain = properties.get("AMP.GAINS").toString();
        String[] gainArr = gain.split(",");
        for (String ga : gainArr) {
            cu.sendCommand("ag" + ga, "set gain", ComportUtilities.READY);
            setHysteresis(header + ",ag" + ga);
        }
    }

    void setHysteresis(String header) {
        String hyst = properties.get("AMP.Hysteresis").toString();
        String[] hystArr = hyst.split(",");
        for (String hy : hystArr) {
            cu.sendCommand("ah" + hy, "set hysteresis", ComportUtilities.READY);
            t6command(header + ",ah" + hy+",");
        }
    }

    void t6command(String header) {
        String out = properties.get("T6.Command").toString();
        String[] outArr = out.split(",");
        for (String ou : outArr) {
            programString(header, ou);


        }
    }

    void programString(String header, String t6) {
        String epc = properties.get("T6.Command").toString();
        String sampleSize = properties.get("SAMPLE.SIZE").toString();
        int sampleSizeInt = Integer.parseInt(sampleSize);
        header +=  t6 + ",";
        for (int i = 0; i < sampleSizeInt;i++){
            String tempHeader = header;
            long startTime = System.currentTimeMillis();
            cu.sendCommand("xw11130212345678C39C", "setup write", ComportUtilities.READY);
            try {
                cu.sendCommand(t6, "program", "XWR1=SUCCESS");
            }
            catch (Exception e){
                System.out.println("error sending command: " + t6);
                tempHeader += "error,";
            }
            long endTime = System.currentTimeMillis();
            long duration = endTime - startTime;
            String newLine=tempHeader + duration;
            pw.println(newLine);
            System.out.println(newLine);
        }


    }
}
