/*
**	Copyright 2026 İlyas Akın
**	Additional terms under GNU GPL section 7 apply: see LICENSE.md.
**
**	This program is free software: you can redistribute it and/or modify
**	it under the terms of the GNU General Public License as published by
**	the Free Software Foundation, either version 3 of the License, or
**	(at your option) any later version.
**
**	This program is distributed in the hope that it will be useful,
**	but WITHOUT ANY WARRANTY; without even the implied warranty of
**	MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
**	GNU General Public License for more details.
**
**	You should have received a copy of the GNU General Public License
**	along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/

// FILE: OptionsScrollBar.h ///////////////////////////////////////////////////////////////////////
//
// The arithmetic of the options screen's scroll bar, apart from the drawing and the window messages
// that use it (OptionsMenu.cpp) so a host test can hold it (Tests/test_options_scroll_bar.cpp).
//
// The bar is the one control a long page is driven by, and it has two jobs: its thumb must reach both
// ends of its track, and a drag that moves the thumb down the screen must take the list towards its
// foot.  A finger's drag can arrive as the distance it moved rather than as the place it stands (the
// touch layer's GWM_TOUCH_SCROLL), and then the thumb's travel has to be scaled to the list's -- the
// whole track is the whole list -- and the fraction a slow drag covers has to be carried, or a
// 300-command page would not move under a one-pixel step.
//
// Every length is in one space, the caller's: the desktop lays the track out in board pixels and a
// phone in its own, and both draw and hit the same figure because they ask the same functions.
////////////////////////////////////////////////////////////////////////////////////////////////////

#pragma once

#ifndef _OPTIONSSCROLLBAR_H_
#define _OPTIONSSCROLLBAR_H_

#include "Lib/BaseType.h"

/// The thumb's length on a track span pixels long holding a list maxScroll pixels past its body, never
/// shorter than leastThumb (a finger's, on a finger's screen) and never longer than the track.
inline Int optionsBarThumb( Int span, Int maxScroll, Int leastThumb )
{
        if( span <= 0 )
                return 0;
        const Int whole = span * span / ( span + max( 0, maxScroll ) );
        return min( span, max( max( 1, leastThumb ), whole ) );
}

/// The thumb's top, down from the track's top, on a list scrolled scroll of maxScroll: the thumb stands
/// on the track's top at 0 and on its foot at maxScroll.
inline Int optionsBarThumbTop( Int scroll, Int maxScroll, Int span, Int thumb )
{
        const Int travel = span - thumb;
        if( travel <= 0 || maxScroll <= 0 )
                return 0;
        return travel * max( 0, min( scroll, maxScroll ) ) / maxScroll;
}

/// Whether a press at x is the bar's: the track itself, or a fingertip's reach either side of it.  A
/// finger's contact is wider than the strip it aims at (28 dp of track, 9 mm of thumb), so a press
/// that missed the strip by a few pixels has to start the drag too, or the one control a long page is
/// driven by cannot be caught at all.
inline Bool optionsBarReach( Int x, Int trackLeft, Int trackRight, Int reach )
{
        return x >= trackLeft - max( 0, reach ) && x <= trackRight + max( 0, reach );
}

/// The list after a press at y on a track whose top is trackTop, the thumb held grab pixels under its own
/// top: the thumb's top lands on y - grab, so a press on the thumb keeps the list where it is and a press
/// on the track anywhere else jumps to the finger.
inline Int optionsBarScrollAt( Int y, Int trackTop, Int span, Int thumb, Int maxScroll, Int grab )
{
        const Int travel = span - thumb;
        if( travel <= 0 || maxScroll <= 0 )
                return 0;
        const Int top = max( 0, min( travel, y - trackTop - grab ) );
        return maxScroll * top / travel;
}

/// The list after a finger holding the thumb has moved pixels down the screen (negative is up), the thumb
/// moving as the track scales it.  The fraction too small to move the list by a whole pixel is kept in
/// *carry, so a slow drag of a long page still reaches its foot.
inline Int optionsBarScrollDragged( Int scroll, Int pixels, Int maxScroll, Int span, Int thumb, Int *carry )
{
        scroll = max( 0, min( scroll, maxScroll ) );
        const Int travel = span - thumb;
        if( travel <= 0 || maxScroll <= 0 || pixels == 0 )
                return scroll;
        const Int64 step = (Int64)pixels * (Int64)maxScroll + (Int64)( carry != NULL ? *carry : 0 );
        const Int moved = (Int)( step / (Int64)travel );
        if( carry != NULL )
                *carry = (Int)( step - (Int64)moved * (Int64)travel );
        const Int out = max( 0, min( maxScroll, scroll + moved ) );
        // a list already at an end takes no more of the finger's way: nothing is owed it
        if( carry != NULL && out != scroll + moved )
                *carry = 0;
        return out;
}

#endif // _OPTIONSSCROLLBAR_H_
