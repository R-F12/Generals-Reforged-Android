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

// FILE: FingerBar.h //////////////////////////////////////////////////////////////////////////////
//
// The arithmetic of a phone's list bar, apart from the drawing that uses it (UIStyle::fingerBar) and
// the press that catches it, so a host test can hold it (Tests/test_finger_bar.cpp).
//
// The bar a page lays out for a list is a 3 px mark: no thumb can see it, and none can catch it.  On a
// finger's screen the bar is therefore drawn in a band a finger's thick, about the mark's middle, and
// that band -- not the mark -- is what a press on the bar has to reach.  Its thumb is as long as the
// rows that show, never shorter than a fingertip's grip, and it reaches both ends of its track: the
// list's first row at the top and its last page at the foot.
////////////////////////////////////////////////////////////////////////////////////////////////////

#pragma once

#ifndef _FINGERBAR_H_
#define _FINGERBAR_H_

#include "GameClient/OptionsScrollBar.h"
#include "Lib/BaseType.h"

/// The band a bar is drawn in and caught by: track widened to thick about its middle, the short way,
/// and kept inside within when one is given (the pane or the list the bar stands in).  A track already
/// thicker than that keeps its own width, so a desktop's bar is left as it was drawn.
inline IRegion2D fingerBarBand( const IRegion2D &track, Int thick, const IRegion2D *within )
{
        IRegion2D band = track;
        const Bool upright = track.hi.y - track.lo.y >= track.hi.x - track.lo.x;
        const Int widest = max( upright ? track.hi.x - track.lo.x : track.hi.y - track.lo.y, max( 0, thick ) );
        Int &before = upright ? band.lo.x : band.lo.y, &after = upright ? band.hi.x : band.hi.y;
        const Int middle = ( before + after ) / 2;
        before = middle - widest / 2;
        after = before + widest;
        if( within != NULL )
        {
                const Int wall = upright ? within->lo.x : within->lo.y, farWall = upright ? within->hi.x : within->hi.y;
                // a band wider than the pane it stands in fills the pane rather than hanging out of it
                if( widest > farWall - wall )
                {
                        before = wall;
                        after = farWall;
                }
                else
                {
                        if( after > farWall )
                        {
                                before -= after - farWall;
                                after = farWall;
                        }
                        if( before < wall )
                        {
                                after += wall - before;
                                before = wall;
                        }
                }
        }
        return band;
}

/// The thumb's length on a track span pixels long holding shown of all rows, never shorter than least
/// (a fingertip's grip on a phone) and never longer than the track.
inline Int fingerBarThumb( Int span, Int shown, Int all, Int least )
{
        if( span <= 0 )
                return 0;
        if( all <= 0 || shown >= all )
                return span;
        const Int share = span * max( 0, shown ) / all;
        return min( span, max( max( 1, least ), share ) );
}

/// The thumb's top, down from the track's top, on a list standing at its first row of all with shown in
/// sight: on the track's top at the first row and on its foot at the last page.
inline Int fingerBarTop( Int first, Int shown, Int all, Int span, Int thumb )
{
        return optionsBarThumbTop( first, max( 0, all - shown ), span, thumb );
}

/// The thumb itself on the band a bar is drawn in: the band's own thickness, as long as the rows that
/// show and never shorter than least, where they stand.  The figure a bar is drawn with and the one a
/// press on it takes hold of are the same, or a thumb taken by its foot would throw the list a thumb's
/// length down the screen the moment the finger moved.
inline IRegion2D fingerBarThumbBox( const IRegion2D &band, Int first, Int shown, Int all, Int least )
{
        IRegion2D grip = band;
        const Bool upright = band.hi.y - band.lo.y >= band.hi.x - band.lo.x;
        const Int span = upright ? band.hi.y - band.lo.y : band.hi.x - band.lo.x;
        const Int thumb = fingerBarThumb( span, shown, all, least );
        const Int top = fingerBarTop( first, shown, all, span, thumb );
        if( upright )
        {
                grip.lo.y = band.lo.y + top;
                grip.hi.y = grip.lo.y + thumb;
        }
        else
        {
                grip.lo.x = band.lo.x + top;
                grip.hi.x = grip.lo.x + thumb;
        }
        return grip;
}

#endif // _FINGERBAR_H_
