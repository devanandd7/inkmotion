package javax.security.sasl;

/**
 * Minimal Android compatibility interface for standard {@code javax.security.sasl.SaslClient}
 * required by MongoDB Java Driver SCRAM-SHA authentication on Android ART.
 */
public interface SaslClient {
    String getMechanismName();

    boolean hasInitialResponse();

    byte[] evaluateChallenge(byte[] challenge) throws SaslException;

    boolean isComplete();

    byte[] unwrap(byte[] incoming, int offset, int len) throws SaslException;

    byte[] wrap(byte[] outgoing, int offset, int len) throws SaslException;

    Object getNegotiatedProperty(String propName);

    void dispose() throws SaslException;
}
