package com.example.dbxcomp;

interface IShizukuCapture {
    int startCapture(int sampleRate);
    byte[] readPcm(int maxBytes);
    String getStatus();
    void stopCapture();
}
