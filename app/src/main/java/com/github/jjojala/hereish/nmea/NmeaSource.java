package com.github.jjojala.hereish.nmea;

/** Producer of raw NMEA sentences, e.g. simulated, Bluetooth SPP or a file. */
public interface NmeaSource {
    interface Listener {
        /** Called on the source's own thread with one complete sentence ("$...*HH"). */
        void onSentence(String sentence);
    }

    void start(Listener listener);

    void stop();
}
