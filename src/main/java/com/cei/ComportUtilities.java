
package com.cei;

import com.fazecast.jSerialComm.SerialPort;
import com.fazecast.jSerialComm.SerialPortDataListener;
import com.fazecast.jSerialComm.SerialPortEvent;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

import java.util.Map;

@Slf4j
public class ComportUtilities {

    public final static String READY = "READY";
    public final static String STOPINVENTORY = "STOPINVENTORY";
    public final static String ANYRESPONSE = "\r\n";   // CRLF response
    public final static String XWR1 = "XWR0=SUCCESS";
    public final static String TAG = "TAG=";
    final Object lock = new Object();
    public int baudRate;
    public int dataBits;
    public int stopBits;
    public int parity;
    Map<String, String> baudRateMap = Map.of("9600", "1",
            "38400", "2",
            "57600", "3",
            "115200", "4",
            "230400", "5",
            "460800", "6",
            "921600", "7"
    );
    boolean blockingReads = false;
    SerialPort comPort;
    String response = "";


    public ComportUtilities(String comPortName) {

        SerialPort[] comPortLst = SerialPort.getCommPorts();
        for (int j = 0; j < comPortLst.length; j++) {
            log.info("Com port avail {} - {}}", comPortLst[j].getDescriptivePortName(), comPortLst[j].getSystemPortName());
            if (comPortLst[j].getSystemPortName().contains(comPortName)) {
                comPort = comPortLst[j];
                break;

            }

        }


//        comPort = comPortLst[0];
        comPort.setFlowControl(0);

        comPort.setNumDataBits(8);
        comPort.setNumStopBits(SerialPort.ONE_STOP_BIT);
        comPort.setParity(SerialPort.NO_PARITY);
        comPort.setFlowControl(SerialPort.FLOW_CONTROL_DISABLED);

        comPort.openPort();
        //comPort.setBaudRate(115200);
        log.info("com port opened com port: {} ", comPort.getDescriptivePortName());
    }


    public void setBaudRate(String baudRate) {
        // see if the current rate is the same set at the tr100
        int rate = Integer.parseInt(baudRate);
        comPort.setBaudRate(rate);
        try {
            response = sendCommand("v", "get version", "READY");

            log.debug("current baud rate is {} - response is {}", baudRate, response);
            return;   // no change is needed.
        } catch (Exception e) {
            // response might not be "ready" if there was already something in the buffer
            if (response.length() > 0 && StringUtils.isAsciiPrintable(response)) {
                log.debug("current baud rate is {} - response is {}", baudRate, response);
                response = sendCommand("v", "get version", "READY");
                return;   // no change is needed.

            }
            log.info("change baud rate to {}", baudRate);
        }
        //
        // need to determine which baud the device is currently at. once found, use it to set the new rate
        //

        baudRateMap.forEach((k, v) -> {

            int newRate = Integer.parseInt(k);
            comPort.setBaudRate(newRate);
            log.info("trying baud rate {}", newRate);
            try {
                sendCommand("v", "get version", "READY");  // this was the correct old rate - change to noe
                log.debug("current baud rate is {} - trying baud rate {}", k, baudRate);
                String tr100Baud = baudRateMap.get(baudRate);
                sendCommand("nb" + tr100Baud, "set baud rate", "READY");
                if (response.toUpperCase().contains("BRS")) {
                    try {
                        sendCommand("brs", "execute maco", "END");

                        //this.baudRate=newRate;
                        log.info("successfully set baud rate to {}", newRate);
                        return;  // we are done - no need to try other rates.  We have the correct baud rate.
                        //  sendCommand("v", "get version", "READY");  // this was the correct old rate - change to noe
                    } catch (Exception e) {
                        log.info("failed to execute brs command");


                    }
                }
                comPort.setBaudRate(Integer.parseInt(baudRate));      // set for new rate
                log.info("successfully set baud rate to {}", newRate);

            } catch (Exception e) {
                log.info("failed to set baud rate to {}", newRate);
            }

        });

        log.error("unable to set baud rate to {}", baudRate);

    }

    public void init(boolean blockingReads, String baudRate) {
        this.blockingReads = blockingReads;
        if (blockingReads) {
            comPort.setComPortTimeouts(SerialPort.TIMEOUT_READ_BLOCKING, 3, 10);
        } else {
            setUpNonBlockingReads();
        }

        setBaudRate(baudRate);


    }

    private void setUpNonBlockingReads() {
        comPort.setComPortTimeouts(SerialPort.TIMEOUT_READ_SEMI_BLOCKING, 0, 10);
        comPort.addDataListener(new SerialPortDataListener() {
            @Override
            public int getListeningEvents() {

                return SerialPort.LISTENING_EVENT_DATA_AVAILABLE;

            }

            @Override
            public void serialEvent(SerialPortEvent serialPortEvent) {

                byte[] buffer = new byte[2048];
                int bytesRead = comPort.readBytes(buffer, 1024);
                synchronized (lock) {
                    response = response + new String(buffer, 0, bytesRead);
                    lock.notify();
                }
            }
        });

    }


    public String setAntennaDefaults(String defaults) {
        String results = "";
        String[] lines = defaults.split("\n");
        for (String line : lines) {
            String[] parts = line.split(":", 2);
            if (parts.length == 2) {
                results += results + sendCommand(parts[0], parts[1], "READY");
            } else {
                log.warn("invalid default line: {}", line);
            }
        }
        return results;
    }


    public String sendCommand(String cmd, String comment, String... waitfor) {
        return sendCommand(cmd, false, comment, waitfor);

    }

    public String sendCommand(String command, boolean waitTillResponse, String comment, String... waitFor) {

        log.debug("sending command {} - comment:{} looking for string:{}", command, comment, waitFor);
        response = "";  // reset the command response
        String fullCommand = command + "\r\n";
        int writeRetryCnt = 3;
        int bytesWritten = 0;

        // try a few times to write the command
        while (bytesWritten < fullCommand.length() && writeRetryCnt > 0) {
            comPort.flushIOBuffers();  // flush any data in the input buffer - we are not expecting anything in there
            bytesWritten = comPort.writeBytes(fullCommand.getBytes(), fullCommand.length());
            writeRetryCnt--;
        }
        if (bytesWritten < fullCommand.length()) {
            log.error("error writing command {} - bytes written:{} ", command, bytesWritten);
            int errorCode = comPort.getLastErrorCode();
            throw new RuntimeException("Error Writing Command: " + command + " - comment: " + comment + " error code: " + errorCode);
        }


        int loopcnt = 0;

        //
        // while reading the response - it may come in single characters or groups - we have to assemble the entire response
        //  before proceeding.  We are looking for the end of message string  passed to us - unless it is the wait forever condition
        // waiting for a tag to pass over the antenna
        //

        long startTime = System.currentTimeMillis();
        int sleepAmount = 5;
        if (command.startsWith("t6")) {
            sleepAmount = 10;
        }
        //boolean continueReading = true;
        // do this till we get the response we want or we loop out and throw exception
        while (true) {
            for (String wait : waitFor) {
                if (response.contains(wait)) {
                    if (log.isDebugEnabled()) {
                        log.debug("command:{} response {}  loopCnt:{}, time to read:{}", command, response, loopcnt, System.currentTimeMillis() - startTime);
                    } else {
                        log.info("command:{}  loopCnt:{}, time to read:{}", command, loopcnt, System.currentTimeMillis() - startTime);
                    }
                    return response;
                }
            }

            try {
                Thread.sleep(sleepAmount);
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
            if (blockingReads) {
                byte[] buffer = new byte[2048];
                //
                // this will only execute if we specify blockingReads - otherwiese we do the non-blocking
                //
                if (Thread.currentThread().isInterrupted()) {             // if interrupted, get out as soon as possible
                    return "";
                }
                int bytesRead = comPort.readBytes(buffer, 1024);
                response = response + new String(buffer, 0, bytesRead);
            } else {
                synchronized (lock) {
                    try {
                        lock.wait(10);
                    } catch (InterruptedException e) {
                        throw new RuntimeException(e);
                    }
                }
            }

            loopcnt++;
            if (loopcnt > 100 && !waitTillResponse) {
                log.error("full response not received: {} ", response);
                int errorCode = comPort.getLastErrorCode();
                throw new RuntimeException("Error Reading Response: " + response + " - comment: " + comment + " error code: " + errorCode);
            } else if (loopcnt > 100) {
                if (log.isDebugEnabled()) {
                    if ((loopcnt % 100) == 0) {
                        System.out.print(".");     // look alive
                    }
                }
            }
        }


//        if (log.isDebugEnabled()) {
//            log.debug("command:{} response {}  loopCnt:{}, time to read:{}", command, response, loopcnt, System.currentTimeMillis() - startTime);
//        } else {
//            log.info("command:{}  loopCnt:{}, time to read:{}", command, loopcnt, System.currentTimeMillis() - startTime);
//        }
        // shouldn't ever get here
        // return response;
    }

    public void close() {
        log.info("closing com port");
        comPort.closePort();
    }
}
