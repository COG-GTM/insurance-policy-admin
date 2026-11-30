package com.acme.insurance.premiumbatch.batch;

/** A premium batch run is already executing; PREMBAT runs are never queued. */
public class RunInProgressException extends RuntimeException {

    public RunInProgressException() {
        super("A premium batch run is already in progress");
    }
}
