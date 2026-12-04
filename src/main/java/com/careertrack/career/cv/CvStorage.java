package com.careertrack.career.cv;

/** Where the PDF files are kept. */
public interface CvStorage {

    /** The storage did not answer, or refused the request. */
    class StorageException extends RuntimeException {
        public StorageException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    boolean available();

    void put(String key, byte[] content);

    byte[] get(String key);

    /** Deleting a file that does not exist is not an error. */
    void delete(String key);
}
