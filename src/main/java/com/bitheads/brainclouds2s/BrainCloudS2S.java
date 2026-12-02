package com.bitheads.brainclouds2s;

import java.io.BufferedReader;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public class BrainCloudS2S implements Runnable {


	public static final String DEFAULT_S2S_URL = "https://api.braincloudservers.com/s2sdispatcher";


	private static final int CLIENT_NETWORK_ERROR = 900;
	private static final int CLIENT_NETWORK_ERROR_TIMEOUT = 90001;
    private static final int SERVER_SESSION_EXPIRED = 40365;
    private static final int MAX_SESSION_RETRIES = 3;
    private static final int INVALID_RESPONSE = 40002;

    private static final int STATE_DISCONNECTED = 0;
    private static final int STATE_AUTHENTICATING = 1;
    private static final int STATE_CONNECTED = 2;

	private static final String MESSAGES = "messages";
	private static final String DATA = "data";
	private static final String SERVER_SECRET = "serverSecret";

    private boolean _isInitialized = false;
    private int _state = STATE_DISCONNECTED;
    private boolean _autoAuth = false;
    private int _retryCount = 0;

    private String _serverUrl;
    private String _appId;
    private String _serverSecret;
    private String _serverName;
    private String _sessionId = null;
    private long _packetId;

    private ScheduledFuture<?> _heartbeatTimer = null;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();

    private boolean _loggingEnabled = false;
    private boolean _showSecretLogs = false;
    private static final String[] SENSITIVE_KEYS = { "secretKey", "serverSecret", "ApiKey", "secret", "token", "X-RTT-SECRET", "sessionId" };
    private long _heartbeatSeconds = 1800;  // Default to 30 mins
    private List<Request> _requestQueue = new ArrayList<Request>();

    // Active request
    private JSONObject _jsonResponse = null;
    private Request _currentRequest = null;
    private long _responseCode = 0;
    private Thread _requestThread = null;
    private Object _lock = new Object();
    
    private RTTComms _rttComms;
    private BrainCloudS2SGlobalFileV3 _globalFileV3;

    // Test seam: replaces the HTTP round trip; the response still goes through runCallbacks.
    Function<JSONObject, JSONObject> _transport = null;

    /**
     * Initialize BrainCloudS2S context
     *
     * @param appId Application ID
     * @param serverName Server name
     * @param serverSecret Server secret key
     * @param url The server url to send the request to. You can use
     *            BrainCloudS2S.DEFAULT_S2S_URL for the default brainCloud servers.
     * @param autoAuth If sets to true, the context will authenticate on the
     *                 first request if it's not already. Otherwise,
     *                 authenticate() or authenticateSync() must be called
     *                 successfully first before doing requests. WARNING: This
     *                 used to be implied true.
     * 
     *                 It is recommended to put this to false, manually
     *                 call authenticate, and wait for a successful response
     *                 before proceeding with other requests.
     */
    public void init(String appId, String serverName, String serverSecret, String url, boolean autoAuth) {
        _packetId = 0;
        _serverUrl = url;
        _appId = appId;
        _serverSecret = serverSecret;
        _serverName = serverName;
        _sessionId = null;
        _isInitialized = true;
        _autoAuth = autoAuth;
        _retryCount = 0;
        _requestQueue.clear();
        
        if(_rttComms == null) {
        	_rttComms = new RTTComms();
        }

        _globalFileV3 = new BrainCloudS2SGlobalFileV3(this);
        _globalFileV3.init(_serverUrl);
    }

    /**
     * Send an S2S request.
     *
     * @param json S2S operation to be sent as JSON object
     * @param callback Callback function
     */
    public void request(JSONObject json, IS2SCallback callback) {
        if (_state == STATE_DISCONNECTED && _autoAuth) {
        	authenticate((BrainCloudS2S context, JSONObject response) -> {
                if (_state == STATE_CONNECTED && response != null && response.getInt("status") == 200) {
                    if (_requestQueue.size() > 0) {
                        Request nextRequest = _requestQueue.get(0);
                        sendRequest(nextRequest.getJson(), nextRequest.getCallback());
                    }
                }
            });
        }
        queueRequest(json, callback);
    }

    /**
     * Send an S2S request.
     *
     * @param json S2S operation to be sent as JSON formatted string.
     * @param callback Callback function
     */
    public void request(String json, IS2SCallBackString callback) {
        JSONObject jsonObject = new JSONObject(json);
        
        request(jsonObject, ((context, jsonData) -> {
            callback.s2sCallback(context, jsonData.toString());
        }));
    }

    private boolean _syncCompleted = false;
    private JSONObject _syncResult = null;

    /*
     * Send an S2S request, and wait for result. This call is blocking.
     * @param json Content to be sent
     * @return Result
     */
    public JSONObject requestSync(JSONObject json) {

        _syncCompleted = false;
        _syncResult = null;
        
        request(json, ((context, jsonData) -> {
            _syncCompleted = true;
            _syncResult = jsonData;
        }));

        Date startTime = new Date();

        while (!_syncCompleted) {
            runCallbacks();

            // Check if we don't timeout (~60 seconds)
            Date now = new Date();

            if (now.getTime() - startTime.getTime() > 20 * 1000) {
                _syncResult = new JSONObject("{\"status\":900,\"message\":\"Request timeout\"}");
                break;
            }

            try {
                Thread.sleep(10); // We run this faster to get better response time
            } catch (InterruptedException e) {
                e.printStackTrace();
                break;
            }
        }

        _syncCompleted = true;

        return _syncResult;
    }
    
    private void startHeartbeat() {
        stopHeartbeat();
        _heartbeatTimer = scheduler.schedule(this, _heartbeatSeconds, TimeUnit.SECONDS);
    }

    private void stopHeartbeat() {
        if (_heartbeatTimer != null) {
            _heartbeatTimer.cancel(true);
        }
    }

    /**
     * Current state of the logger.
     * @return True if log messages are to be printed to the console
     */
    public boolean getLogEnabled() {
        return _loggingEnabled;
    }
    
    public String getAppId() {
    	return _appId;
    }

    public String getServerUrl() {
        return _serverUrl;
    }

    public BrainCloudS2SGlobalFileV3 getGlobalFileV3() {
        return _globalFileV3;
    }

    public String getSessionId() {
    	return _sessionId;
    }

    public boolean isIsInitialized() {
        return _isInitialized;
    }

    /*
     * Set whether S2S messages and errors are logged to the console
     * @param isEnabled Will log if true. Default false
     */
    public void setLogEnabled(boolean isEnabled) {
        _loggingEnabled = isEnabled;
    }

    /**
     * Control whether sensitive fields (serverSecret, token, etc.) are shown in logs.
     * When false (default), those values are replaced with [REDACTED].
     * @param enabled Show secrets if true. Default false
     */
    public void showSecretLogs(boolean enabled) {
        _showSecretLogs = enabled;
    }

    private String redactSecretKeys(String s) {
        for (String key : SENSITIVE_KEYS) {
            String search = "\"" + key + "\":";
            int keyStart = s.indexOf(search);
            while (keyStart >= 0) {
                // Skip past the colon and any whitespace (handles both compact and pretty-printed JSON)
                int pos = keyStart + search.length();
                while (pos < s.length() && s.charAt(pos) != '"') pos++;
                if (pos >= s.length()) break;
                int valueStart = pos + 1; // skip opening quote
                int valueEnd = s.indexOf('"', valueStart);
                if (valueEnd < 0) break;
                s = s.substring(0, valueStart) + "[REDACTED]" + s.substring(valueEnd);
                keyStart = s.indexOf(search, valueStart + 10);
            }
        }
        return s;
    }

    private JSONObject createPacket(JSONObject json) {
        JSONObject allMessages;
        // If already a wrapped in a packet then just update it.
        if (json.has("sessionId") && json.has("packetId")) {
            allMessages = json;
        } else {
            JSONArray messages = new JSONArray();
            messages.put(json);

            allMessages = new JSONObject();
            allMessages.put(MESSAGES, messages);
        }
        allMessages.put("sessionId", _sessionId);
        allMessages.put("packetId", _packetId);
        return allMessages;
    }

    // The message at index, else the packet itself (packet-level errors have no messageResponses).
    private static JSONObject messageAt(int index, JSONObject packet) {
        if (packet == null) return null;
        JSONArray messageResponses = packet.optJSONArray("messageResponses");
        if (messageResponses != null && messageResponses.length() > index) {
            JSONObject message = messageResponses.optJSONObject(index);
            if (message != null) return message;
        }
        return packet;
    }

    private JSONObject extractResponseAt(int index, JSONObject packet) {
        JSONObject message = messageAt(index, packet);
        return message != null && message.has("status") ? message : generateError(CLIENT_NETWORK_ERROR, INVALID_RESPONSE, "Empty response");
    }

    /**
     * True when the response reports SERVER_SESSION_EXPIRED, at message or packet level.
     */
    static boolean isSessionExpired(JSONObject packet) {
        JSONObject message = messageAt(0, packet);
        return message != null
            && message.optInt("status", 200) != 200
            && message.optInt("reason_code") == SERVER_SESSION_EXPIRED;
    }

    private JSONObject generateError(int statusCode, int reasonCode, String statusMessage) {
        JSONObject jsonError = new JSONObject();
        try {
            jsonError.put("status", statusCode);
            jsonError.put("reason_code", reasonCode);
            jsonError.put("severity", "ERROR");
            jsonError.put("status_message", statusMessage);
        } catch (JSONException je) {
            logException("Error encoding error", je);
        }
        return jsonError;
    }

    private void failAllRequests(JSONObject message) {
        List<Request> queue = new ArrayList<Request>(_requestQueue); // Create a copy
        _requestQueue.clear();
        _retryCount = 0;
        for (int i = 0; i < queue.size(); i++) {
            Request request = queue.get(i);
				callCallback(request.getCallback(), this, message);
        }
    }


	public void authenticate(IS2SCallBackString callback) {
		authenticate((IS2SCallback)(context, jsonData) -> {
			callCallback(callback, context, jsonData.toString());
		});
	}


    /*
     * Authenticate with brainCloud. If autoAuth is set to false, which is
     * the default, this must be called successfully before doing other
     * requests. See BrainCloudS2S.init
     * @param callback Callback function
     */
    public void authenticate(IS2SCallback callback) {
        _state = STATE_AUTHENTICATING;

        JSONObject authenticateData = new JSONObject();
        authenticateData.put("appId", _appId);
        authenticateData.put("serverName", _serverName);
        authenticateData.put(SERVER_SECRET, _serverSecret);

        JSONObject authenticateMsg = new JSONObject();
        authenticateMsg.put("service", "authenticationV2");
        authenticateMsg.put("operation", "AUTHENTICATE");
        authenticateMsg.put(DATA, authenticateData);

        JSONArray messages = new JSONArray();
        messages.put(authenticateMsg);

        JSONObject allMessages = new JSONObject();
        allMessages.put(MESSAGES, messages);
        _packetId = 0;
        allMessages.put("packetId", _packetId);

        sendRawRequest(allMessages, (BrainCloudS2S context, JSONObject rawResponse) -> {
            JSONObject message = extractResponseAt(0, rawResponse);
            try {
                if (message.optInt("status") == 200 && message != rawResponse) {

                    JSONObject data = message.getJSONObject(DATA);

                    _state = STATE_CONNECTED;
                    _packetId = rawResponse.getLong("packetId") + 1;
                    _sessionId = data.getString("sessionId");

                    // Start heart beat
                    if (data.has("heartbeatSeconds")) {
                        _heartbeatSeconds = data.getLong("heartbeatSeconds");
                    }
                    startHeartbeat();
                } else {
                    // Queued requests (incl. one awaiting re-auth) get the auth failure
                    failAllRequests(message);
                    _state = STATE_DISCONNECTED;
                }
            } catch (JSONException e) {
                logException("JSON ERROR in auth response", e);
                message = generateError(CLIENT_NETWORK_ERROR, INVALID_RESPONSE, e.getMessage());
                failAllRequests(message);
                disconnect();
            }

            callCallback(callback, context, message);
        });
    }

    private void queueRequest(JSONObject jsonRequest, IS2SCallback callback) {
    	_requestQueue.add(new Request(jsonRequest, callback));

        // If only 1 in the queue, then send the request immediately
        // Also make sure we're not in the process of authenticating
        if (_requestQueue.size() == 1 && _state != STATE_AUTHENTICATING) {
            sendRequest(jsonRequest, callback);
        }
    }

    private void reAuth() {
        // On failure authenticate() has already failed the whole queue
        authenticate((BrainCloudS2S context, JSONObject response) -> {
            if (_state == STATE_CONNECTED && _requestQueue.size() > 0) {
                Request nextRequest = _requestQueue.get(0);
                sendRequest(nextRequest.getJson(), nextRequest.getCallback());
            }
        });
    }

	// Raw http request, we don't extract the messageReponses from this, and we
	// don't wrap in the session id and packet id. This is just raw send/recv
	private void sendRawRequest(JSONObject jsonRequest, IS2SCallback callback) {
		synchronized(_lock) {
			_currentRequest = new Request(jsonRequest, callback);
			_jsonResponse = null;
		}

		stopHeartbeat(); // Will restart after request is done

		if (_transport != null) {
			logRequest(jsonRequest);
			JSONObject response = _transport.apply(jsonRequest);
			synchronized(_lock) {
				_responseCode = HttpURLConnection.HTTP_OK;
				_jsonResponse = response != null ? response : generateError(CLIENT_NETWORK_ERROR, CLIENT_NETWORK_ERROR, "Network error");
			}
			return;
		}

		_requestThread = new Thread(() -> {

			HttpURLConnection connection = null;

			try {
				connection = (HttpURLConnection) new URL(_serverUrl).openConnection();
				connection.setDoOutput(true);
				connection.setRequestMethod("POST");
				connection.setRequestProperty("Content-Type", "application/json");
				connection.setRequestProperty("charset", "utf-8");

				String body = new StringBuilder().append(jsonRequest.toString()).append("\r\n\r\n").toString();
				byte[] postData = body.getBytes("UTF-8");
				connection.setRequestProperty("Content-Length", Integer.toString(postData.length));

				logRequest(jsonRequest);

				connection.connect();

				try (DataOutputStream wr = new DataOutputStream(connection.getOutputStream())) {
					wr.write(postData);
				}
			}
			catch (SocketTimeoutException e) {
				logException("TIMEOUT sending request", e);
				synchronized(_lock) {
					_jsonResponse = generateError(CLIENT_NETWORK_ERROR, CLIENT_NETWORK_ERROR_TIMEOUT, "Network timeout error");
				}
				return;
			}
			catch (IOException e) {
				logException("ERROR sending request", e);
				synchronized(_lock) {
					_jsonResponse = generateError(CLIENT_NETWORK_ERROR, CLIENT_NETWORK_ERROR, "Network error");
				}
				return;
			}

			String responseBody = readResponseBody(connection);

			// Get server response
			synchronized(_lock) {
				try {
					_responseCode = connection.getResponseCode();
					if (_responseCode == HttpURLConnection.HTTP_OK || _responseCode == HttpURLConnection.HTTP_FORBIDDEN) {
						_jsonResponse = new JSONObject(responseBody);
					}
					else {
						logString("ERROR making request [status:" + _responseCode + "]");
						_jsonResponse = generateError(CLIENT_NETWORK_ERROR, INVALID_RESPONSE, responseBody);
					}
				}
				catch (IOException e) {
					logException("ERROR reading response code", e);
					_jsonResponse = generateError(CLIENT_NETWORK_ERROR, INVALID_RESPONSE, e.getMessage());
				}
				catch (JSONException e) {
					logException("ERROR parsing response json [body:" + responseBody + "]", e);
					_jsonResponse = generateError(CLIENT_NETWORK_ERROR, INVALID_RESPONSE, e.getMessage());
				}
			}
	});
		_requestThread.start();
	}

	private void sendRequest(JSONObject jsonRequest, IS2SCallback callback) {
		// Only a request sent with a session can expire; one sent before authenticate() just fails
		boolean hadSession = _sessionId != null;
		sendRawRequest(createPacket(jsonRequest), (BrainCloudS2S context, JSONObject response) -> {
			_packetId++;

			// Expired: re-auth and resend this request, which stays at the head of the queue
			if (hadSession && isSessionExpired(response) && _retryCount < MAX_SESSION_RETRIES) {
				_retryCount++;
				logString("Session expired, re-authenticating [retry:" + _retryCount + "]");
				stopHeartbeat();
				_packetId = 0;
				_sessionId = null;
				_state = STATE_DISCONNECTED;
				reAuth();
				return;
			}

			if (_requestQueue.size() > 0) {
				_requestQueue.remove(0); // Remove this request
			}
			_retryCount = 0;

			callCallback(callback, this, extractResponseAt(0, response));

			// Do next request in queue
			if (/*_state == STATE_CONNECTED && */_requestQueue.size() > 0) {
				Request nextRequest = _requestQueue.get(0);
				sendRequest(nextRequest.getJson(), nextRequest.getCallback());
			}
		});
	}


    private String readResponseBody(HttpURLConnection connection) {
        String responseBody = "";
        try {
            // Get server response
            BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8));
            String line;
            StringBuilder builder = new StringBuilder();
            while ((line = reader.readLine()) != null) {
                builder.append(line);
            }
            responseBody = builder.toString();
        } catch (IOException e) {
            // In case of IOException we need to read body from ErrorSream
            try {
                // Chunked error bodies have no content length
                if (connection.getErrorStream() != null) {
                    BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getErrorStream(), StandardCharsets.UTF_8));
                    String line;
                    StringBuilder builder = new StringBuilder();
                    while ((line = reader.readLine()) != null) {
                        builder.append(line);
                    }
                    responseBody = builder.toString();
                }
            } catch (IOException e2) {
                responseBody = "{\"status\":500,\"severity\":\"ERROR\" ,\"reason_code\":0,\"status_message\":\""+e2.getMessage()+"\"}";
            }
        } catch (Exception e) {
            responseBody = "{\"status\":500,\"severity\":\"ERROR\" ,\"reason_code\":0,\"status_message\":\""+e.getMessage()+"\"}";
            
        }
        return responseBody;
    }


	private void logString(String s) {
		logString(s, Instant.now());
	}


	private void logException(String msg, Exception e) {

		String buf = new StringBuilder()
				.append(msg)
				.append(" [e:")
				.append(e.getClass().getSimpleName())
				.append(" m:")
				.append(e.getMessage())
				.append(']')
				.toString();

		logString(buf, Instant.now());
	}


	private void logString(String s, Instant timestamp) {

		if (_loggingEnabled) {
			 String redacted = _showSecretLogs ? s : redactSecretKeys(s);
			 // for now use System.out as unit tests do not support android.util.log class
			 String log = new StringBuilder("#BCC ")
					 .append(DateTimeFormatter.ISO_INSTANT.format(timestamp))
					 .append(' ')
					 .append(redacted)
					 .toString();

			 System.out.println(log);
		}
	}


  @Override
    public void run() {
        if (_sessionId != null) {
            JSONObject heartbeatMsg = new JSONObject();
            heartbeatMsg.put("service", "heartbeat");
            heartbeatMsg.put("operation", "HEARTBEAT");
            request(heartbeatMsg, null);
        }
    }

    /**
     * Terminate current session from server.
     * (New Session will automatically be created on next request)
     */
    public void disconnect() {
        stopHeartbeat();

        _state = STATE_DISCONNECTED;
        _retryCount = 0;
        _packetId = 0;
        _sessionId = null;
        _requestQueue.clear();

        if (_globalFileV3 != null) _globalFileV3.disconnect();
    }
    
    public void enableRTT(IRTTConnectCallback connectCallback) {
    	_rttComms.enableRTT(this, connectCallback);
    }
    
    public void disableRTT() {
    	_rttComms.disableRTT();
    }
    
    public boolean getRTTEnabled() {
    	return _rttComms.rttIsEnabled();
    }
    
    public void registerRTTRawCallback(IRTTCallback rttRawCallback) {
    	_rttComms.registerRTTRawCallback(rttRawCallback);
    }
    
    public void deregisterRTTRawCallback() {
    	_rttComms.deregisterRTTRawCallback();
    }

    /*
     * Update requests and perform callbacks on the calling thread.
     */
    public void runCallbacks() {
        runCallbacks(0);

        _rttComms.runCallbacks();
        _globalFileV3.runCallbacks();
    }

    /*
     * Update requests and perform callbacks on the calling thread.
     * @param timeoutMS Time to block on the call in milliseconds. 
     *                  Pass 0 to return immediately.
     */
    public void runCallbacks(long timeoutMS) {

        long startTime = java.lang.System.currentTimeMillis();

        while (true) {

            JSONObject response = null;
            Request request = null;
            long responseCode = 0;

            synchronized(_lock) {
                if (_jsonResponse != null && _currentRequest != null) { // There's been a packet response

                    response = _jsonResponse;
                    responseCode = _responseCode;
                    request = _currentRequest;

                    _requestThread = null;
                    _jsonResponse = null;
                    _currentRequest = null;
                }
            }

            if (response != null && request != null) {

                logResponse(response, responseCode);

                // Start heartbeat 
                startHeartbeat();

					 callCallback(request.getCallback(), this, response);

                break; // We got a response, leave.
            }

            if (System.currentTimeMillis() - startTime > timeoutMS)
                break;

            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                e.printStackTrace();
                break;
            }
        }
    }


	private void callCallback(IS2SCallback callback, BrainCloudS2S context, JSONObject json) {

		if (callback != null) {
			try {
				callback.s2sCallback(this, json);
			}
			catch (Exception e) {
				logException("WARN error in callback", e);
			}
		}
	}


	private void callCallback(IS2SCallBackString callback, BrainCloudS2S context, String message) {

		if (callback != null) {
			try {
				callback.s2sCallback(this, message);
			}
			catch (Exception e) {
				logException("WARN error in callback", e);
			}
		}
	}


	private void logRequest(JSONObject request) {

		if (_loggingEnabled) {
			String msg = new StringBuilder("OUTGOING: ")
					.append(request.toString(2))
					.toString();
			logString(msg);
		}
	}


	private void logResponse(JSONObject response, long responseCode) {

		// to avoid taking the json parsing hit even when logging is disabled
		if (_loggingEnabled) {
			try {
				String msg = new StringBuilder("INCOMING (")
						.append(responseCode).append("): ").append(response.toString(2))
						.toString();
				logString(msg);
			} 
			catch (JSONException e) {
				logException("JSON ERROR parsing response", e);
			}
		 }
	}
}
