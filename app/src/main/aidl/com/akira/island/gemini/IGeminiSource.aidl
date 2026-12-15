package com.akira.island.gemini;

import com.akira.island.gemini.IGeminiEvents;

interface IGeminiSource {
    void start(IGeminiEvents events, int userId) = 0;
    void stop() = 1;
    boolean showAssistant() = 2;
    boolean hideAssistant() = 3;
    void destroy() = 16777114;
}
