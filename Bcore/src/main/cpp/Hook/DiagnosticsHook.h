#ifndef BLACKBOX_DIAGNOSTICSHOOK_H
#define BLACKBOX_DIAGNOSTICSHOOK_H

// Crash diagnostics: native fatal-signal logging and pthread_create failure logging.
// Logging only; nothing is suppressed. Signals are always chained to the previous handler.
class DiagnosticsHook {
public:
    static void init();
};

#endif
