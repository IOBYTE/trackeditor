# The jar's build stamp: writes its manifest again with four attributes added, so
# one build can be told from another (utils/EditorJar.java reads them):
#   Build-Time     when it was packed (UTC)
#   Build-Host     the computer it was built on
#   Build-Commit   the commit it was built from, or "not known" (no Git, or not a
#                  Git checkout)
#   Build-Changes  how many tracked files differed from that commit, the jar left
#                  out, or "not known"
#   Build-Sources  what the jar was built from: the first 16 hex digits of the
#                  SHA-256 of a line for each source, sorted by path: its path, a
#                  space and the SHA-256 of its text with the CR at the end of each
#                  line dropped (so a Windows checkout and a Linux one agree), the
#                  last line's too, then a line feed
# The packing script (CMakeLists.txt) includes it before jar cfm; with its
# variables given it also runs alone: cmake -D... -P cmake/stamp.cmake
#   SOURCE_DIR        where the sources are (the paths in SOURCE_FILE are from there)
#   SOURCE_FILE       the sources, a path a line
#   MANIFEST          the manifest without the stamp
#   STAMPED_MANIFEST  the manifest to write (MANIFEST.stamped when not given)
#   GIT_EXE           Git, or nothing
#   JAR_FILE          the jar, left out of Build-Changes (it's tracked, and the
#                     build changes it), or nothing

string(TIMESTAMP _STAMP_TIME "%Y-%m-%dT%H:%M:%SZ" UTC)
cmake_host_system_information(RESULT _STAMP_HOST QUERY HOSTNAME)
if(NOT _STAMP_HOST)
   set(_STAMP_HOST "not known")
endif()

set(_STAMP_COMMIT "not known")
set(_STAMP_CHANGES "not known")
if(GIT_EXE)
   execute_process(COMMAND "${GIT_EXE}" rev-parse --short=12 HEAD
                   WORKING_DIRECTORY "${SOURCE_DIR}"
                   OUTPUT_VARIABLE _STAMP_OUT OUTPUT_STRIP_TRAILING_WHITESPACE
                   RESULT_VARIABLE _STAMP_RC ERROR_QUIET)
   if(_STAMP_RC EQUAL 0 AND _STAMP_OUT MATCHES "^[0-9a-f]+$")
      set(_STAMP_COMMIT "${_STAMP_OUT}")
      # tracked files only: what the tests leave in the repository isn't a change,
      # and a source not yet added is in Build-Sources all the same
      set(_STAMP_EXCLUDE)
      if(JAR_FILE)
         file(RELATIVE_PATH _STAMP_JAR "${SOURCE_DIR}" "${JAR_FILE}")
         if(NOT _STAMP_JAR MATCHES "^\\.\\./")
            set(_STAMP_EXCLUDE ":(exclude)${_STAMP_JAR}")
         endif()
      endif()
      execute_process(COMMAND "${GIT_EXE}" status --porcelain --untracked-files=no -- . ${_STAMP_EXCLUDE}
                      WORKING_DIRECTORY "${SOURCE_DIR}"
                      OUTPUT_VARIABLE _STAMP_OUT RESULT_VARIABLE _STAMP_RC ERROR_QUIET)
      if(_STAMP_RC EQUAL 0)
         string(REGEX MATCHALL "[^\n]+" _STAMP_LINES "${_STAMP_OUT}")
         list(LENGTH _STAMP_LINES _STAMP_CHANGES)
      endif()
   endif()
endif()

file(STRINGS "${SOURCE_FILE}" _STAMP_SOURCES)
list(SORT _STAMP_SOURCES)
set(_STAMP_LIST "")
foreach(_STAMP_SOURCE ${_STAMP_SOURCES})
   # (file(READ) drops the CR at the end of each line itself, the last one's too)
   file(READ "${SOURCE_DIR}/${_STAMP_SOURCE}" _STAMP_TEXT)
   string(SHA256 _STAMP_HASH "${_STAMP_TEXT}")
   string(APPEND _STAMP_LIST "${_STAMP_SOURCE} ${_STAMP_HASH}\n")
endforeach()
string(SHA256 _STAMP_ALL "${_STAMP_LIST}")
string(SUBSTRING "${_STAMP_ALL}" 0 16 _STAMP_ALL)

if(NOT STAMPED_MANIFEST)
   set(STAMPED_MANIFEST "${MANIFEST}.stamped")
endif()
# (a manifest's lines are 72 bytes at most: these are well within it)
file(READ "${MANIFEST}" _STAMP_BASE)
if(NOT _STAMP_BASE MATCHES "\n$")
   set(_STAMP_BASE "${_STAMP_BASE}\n")
endif()
file(WRITE "${STAMPED_MANIFEST}" "${_STAMP_BASE}Build-Time: ${_STAMP_TIME}
Build-Host: ${_STAMP_HOST}
Build-Commit: ${_STAMP_COMMIT}
Build-Changes: ${_STAMP_CHANGES}
Build-Sources: ${_STAMP_ALL}
")
if(_STAMP_CHANGES MATCHES "^[0-9]+$")
   message(STATUS "Build stamp: sources ${_STAMP_ALL}, commit ${_STAMP_COMMIT}, changed files: ${_STAMP_CHANGES}")
else()
   message(STATUS "Build stamp: sources ${_STAMP_ALL}, commit ${_STAMP_COMMIT}")
endif()
