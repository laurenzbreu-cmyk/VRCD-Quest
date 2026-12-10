package com.deliciousmeatpop.vrcd.service;

interface IDeckService {

    void destroy() = 16777114; // reserved by the Shizuku server

    /**
     * Runs [command] with shell (ADB) identity.
     * Returns "<exitCode>\u0001<stdout+stderr>\u0001".
     */
    String exec(String command) = 1;
}
