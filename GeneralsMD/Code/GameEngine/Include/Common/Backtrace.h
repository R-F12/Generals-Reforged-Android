/*
**      Copyright 2026 İlyas Akın
**      Additional terms under GNU GPL section 7 apply: see LICENSE.md.
**
**      This program is free software: you can redistribute it and/or modify
**      it under the terms of the GNU General Public License as published by
**      the Free Software Foundation, either version 3 of the License, or
**      (at your option) any later version.
**
**      This program is distributed in the hope that it will be useful,
**      but WITHOUT ANY WARRANTY; without even the implied warranty of
**      MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
**      GNU General Public License for more details.
**
**      You should have received a copy of the GNU General Public License
**      along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/

// FILE: Backtrace.h ///////////////////////////////////////////////////////////////////////////////
// Desc:   The frames of the calling thread, on platforms whose C library has execinfo and on those
//         whose does not.
///////////////////////////////////////////////////////////////////////////////////////////////////

/* execinfo's backtrace() is glibc's and macOS's.  bionic only declares it from API 33, while the
         APK installs on Android 10 (API 29), so at that floor a call is "use of undeclared identifier"
         and the game does not compile at all.  What the NDK does have on every API is <unwind.h>,
         the same unwinder backtrace() walks, so below 33 zh_backtrace() walks it itself: call sites
         write one name on every platform instead of an #if in the middle of a diagnostic.

         The frames start where backtrace()'s start: frame 0 is the call site inside the function that
         called zh_backtrace, so a caller that skips frames counts the same on both. */

#pragma once

#include <stddef.h>

#if defined(__ANDROID__) && defined(__ANDROID_API__) && (__ANDROID_API__ < 33)
#define ZH_BACKTRACE_WALKS_THE_UNWINDER 1
#else
#define ZH_BACKTRACE_WALKS_THE_UNWINDER 0
#endif

#if ZH_BACKTRACE_WALKS_THE_UNWINDER

#include <stdint.h>
#include <unwind.h>

namespace ZhBacktrace
{
        struct Walk
        {
                void **Frames;
                int Capacity;
                int Count;
        };

        inline _Unwind_Reason_Code Step( _Unwind_Context *context, void *state )
        {
                Walk *walk = static_cast<Walk *>( state );
                const uintptr_t ip = static_cast<uintptr_t>( _Unwind_GetIP( context ) );
                if (ip == 0)
                        return _URC_NO_REASON;
                if (walk->Count < walk->Capacity)
                        walk->Frames[ walk->Count++ ] = (void *)ip;
                return (walk->Count < walk->Capacity) ? _URC_NO_REASON : _URC_END_OF_STACK;
        }
}

/** backtrace() below API 33: fills frames with the caller's chain and returns how many it wrote. */
inline int zh_backtrace( void **frames, int count )
{
        if (frames == NULL || count <= 0)
                return 0;
        ZhBacktrace::Walk walk = { frames, count, 0 };
        _Unwind_Backtrace( ZhBacktrace::Step, &walk );
        return walk.Count;
}

#else

#include <execinfo.h>

/** backtrace() where the C library has it, so a call site names one function on every platform. */
inline int zh_backtrace( void **frames, int count ) { return backtrace( frames, count ); }

#endif
