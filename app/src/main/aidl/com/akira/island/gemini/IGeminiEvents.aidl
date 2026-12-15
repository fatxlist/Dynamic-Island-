package com.akira.island.gemini;

oneway interface IGeminiEvents {
    void onSessionState(int state, long elapsedMillis);
    void onSourceState(int state);
}
