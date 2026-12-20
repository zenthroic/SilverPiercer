#pragma once
#include <stdio.h>
#define ALOGD(...) ((void) 0)
#define ALOGE(...) (fprintf(stderr, "E: " __VA_ARGS__), fputc('\n', stderr))
