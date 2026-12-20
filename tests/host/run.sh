#!/bin/sh
# Host test for the native path-redirect logic. Run only when asked; needs a C++17 compiler.
# IO.cpp/IO.h are copied next to the stubs so quoted includes pick the stubs, not the NDK headers.
set -e
cd "$(dirname "$0")/../.."
CXX=${CXX:-c++}
W=$(mktemp -d)
cp Bcore/src/main/cpp/IO.cpp Bcore/src/main/cpp/IO.h tests/host/stubs/* tests/host/io_redirect_test.cpp "$W"/
$CXX -std=c++17 -I"$W" "$W/io_redirect_test.cpp" "$W/IO.cpp" -o "$W/t" -lpthread
"$W/t"
