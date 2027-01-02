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

// FILE: test_finger_bar.cpp //////////////////////////////////////////////////////////////////////
//
// A phone's list bar (GameClient/FingerBar.h), held to what a player asks of one: it is drawn in a band
// a finger can see and catch, its thumb is as long as the rows that show and never shorter than a
// fingertip's grip, and it reaches both ends of its track -- the first row at the top, the last page at
// the foot -- whatever the list's length.
//
// Built on its own: no engine, no display, no window.
////////////////////////////////////////////////////////////////////////////////////////////////////

#include "GameClient/FingerBar.h"
#include "GameClient/OptionsScrollBar.h"

#include <stdio.h>

static int s_failures = 0;
static int s_checks = 0;

#define CHECK( cond ) do { \
        ++s_checks; \
        if( !( cond ) ) \
        { \
                ++s_failures; \
                printf( "FAIL %s:%d: %s\n", __FILE__, __LINE__, #cond ); \
        } \
} while( 0 )

#define CHECK_EQ( got, want ) do { \
        ++s_checks; \
        const Int _got = (Int)( got ), _want = (Int)( want ); \
        if( _got != _want ) \
        { \
                ++s_failures; \
                printf( "FAIL %s:%d: %s is %d, expected %d\n", __FILE__, __LINE__, #got, _got, _want ); \
        } \
} while( 0 )

// a phone's bar: the 3 px strip a page lays out, the finger's 23 it is drawn in, the fingertip's 113
// of grip, and the map grid's 768 rows' band
static const Int MARK = 3;
static const Int THICK = 23;
static const Int LEAST = 113;
static const Int SPAN = 768;

static IRegion2D region( Int left, Int top, Int right, Int bottom )
{
        IRegion2D r;
        r.lo.x = left;
        r.lo.y = top;
        r.hi.x = right;
        r.hi.y = bottom;
        return r;
}

//-------------------------------------------------------------------------------------------------
// The mark a page lays out becomes a band a finger can see, centred on the mark's own middle
static void the_band_is_a_fingers_wide_about_the_mark( void )
{
        const IRegion2D mark = region( 954, 130, 954 + MARK, 130 + SPAN );
        const IRegion2D band = fingerBarBand( mark, THICK, NULL );
        CHECK_EQ( band.hi.x - band.lo.x, THICK );
        CHECK_EQ( ( band.lo.x + band.hi.x ) / 2, ( mark.lo.x + mark.hi.x ) / 2 );
        // the long way is the mark's own: a bar's length is the list's, not a finger's
        CHECK_EQ( band.lo.y, mark.lo.y );
        CHECK_EQ( band.hi.y, mark.hi.y );

        // a strip already thicker than a finger keeps its width, so a desktop's bar is untouched
        const IRegion2D wide = region( 900, 130, 940, 130 + SPAN );
        CHECK_EQ( fingerBarBand( wide, THICK, NULL ).hi.x - fingerBarBand( wide, THICK, NULL ).lo.x, 40 );

        // a bar lying down widens the other way
        const IRegion2D flat = region( 200, 500, 200 + SPAN, 503 );
        const IRegion2D flatBand = fingerBarBand( flat, THICK, NULL );
        CHECK_EQ( flatBand.hi.y - flatBand.lo.y, THICK );
        CHECK_EQ( ( flatBand.lo.y + flatBand.hi.y ) / 2, ( flat.lo.y + flat.hi.y ) / 2 );
        CHECK_EQ( flatBand.hi.x, flat.hi.x );
}

//-------------------------------------------------------------------------------------------------
// The band stays inside the pane the bar stands in, so a bar at a box's edge is not drawn over the
// page beside it -- and a bar with no pane to respect is left where the list put it
static void the_band_stays_in_its_pane( void )
{
        const IRegion2D within = region( 100, 100, 1400, 900 );
        // a mark at the pane's own right edge moves in by half the band
        const IRegion2D edge = region( 1397, 130, 1400, 130 + SPAN );
        const IRegion2D band = fingerBarBand( edge, THICK, &within );
        CHECK_EQ( band.hi.x, within.hi.x );
        CHECK_EQ( band.hi.x - band.lo.x, THICK );

        // a mark at its left edge too, and one in the middle is not moved at all
        const IRegion2D left = region( 100, 130, 103, 130 + SPAN );
        CHECK_EQ( fingerBarBand( left, THICK, &within ).lo.x, within.lo.x );
        const IRegion2D middle = region( 700, 130, 703, 130 + SPAN );
        const IRegion2D kept = fingerBarBand( middle, THICK, &within );
        CHECK_EQ( kept.lo.x, fingerBarBand( middle, THICK, NULL ).lo.x );

        // a band wider than the pane it is in fills it rather than hanging out of it
        const IRegion2D small = region( 100, 100, 110, 900 );
        const IRegion2D filled = fingerBarBand( middle, THICK, &small );
        CHECK( filled.lo.x >= small.lo.x );
        CHECK( filled.hi.x <= small.hi.x );
}

//-------------------------------------------------------------------------------------------------
// The thumb is the rows' share of the track, and never a mark a thumb cannot catch
static void the_thumb_is_the_rows_share_and_a_fingers_grip( void )
{
        // four rows of ten, on a track 768 long: a third of it, well past a fingertip
        CHECK_EQ( fingerBarThumb( SPAN, 4, 10, LEAST ), SPAN * 4 / 10 );
        // three rows of a thousand: the fingertip's grip, not a hairline
        CHECK_EQ( fingerBarThumb( SPAN, 3, 1000, LEAST ), LEAST );
        // nothing in sight, or nothing at all: the whole track, never a negative or a longer thumb
        CHECK_EQ( fingerBarThumb( SPAN, 0, 10, LEAST ), LEAST );
        CHECK_EQ( fingerBarThumb( SPAN, 10, 10, LEAST ), SPAN );
        CHECK_EQ( fingerBarThumb( SPAN, 4, 0, LEAST ), SPAN );
        CHECK_EQ( fingerBarThumb( 0, 4, 10, LEAST ), 0 );
        // a grip longer than the track, and a list shorter than its body
        CHECK_EQ( fingerBarThumb( 40, 100, 1000, LEAST ), 40 );
        CHECK_EQ( fingerBarThumb( SPAN, 12, 10, LEAST ), SPAN );
}

//-------------------------------------------------------------------------------------------------
// The thumb reaches both ends of its track, and stands where the list does between them
static void the_thumb_reaches_both_ends( void )
{
        for( Int all = 4; all <= 4000; all *= 7 )
        {
                const Int shown = min( all, 3 ), thumb = fingerBarThumb( SPAN, shown, all, LEAST );
                // the first row: the thumb on the track's top
                CHECK_EQ( fingerBarTop( 0, shown, all, SPAN, thumb ), 0 );
                // the last page: its foot on the track's foot
                const Int last = max( 0, all - shown );
                CHECK_EQ( fingerBarTop( last, shown, all, SPAN, thumb ), SPAN - thumb );
                // between them it moves with the list, never past either end
                CHECK_EQ( fingerBarTop( -9, shown, all, SPAN, thumb ), 0 );
                CHECK_EQ( fingerBarTop( last + 9, shown, all, SPAN, thumb ), SPAN - thumb );
                if( last > 1 )
                {
                        const Int half = fingerBarTop( last / 2, shown, all, SPAN, thumb );
                        CHECK( half > 0 && half < SPAN - thumb );
                }
        }
        // a list whose every row fits has one place for its thumb
        CHECK_EQ( fingerBarTop( 0, 8, 8, SPAN, fingerBarThumb( SPAN, 8, 8, LEAST ) ), 0 );
}

//-------------------------------------------------------------------------------------------------
// A thumb taken by its foot stays under the finger: the figure a bar is drawn with is the one a press
// takes hold of (fingerBarThumbBox), so taking the thumb moves nothing, and only a press beside it jumps
static void the_thumb_taken_stays_under_the_finger( void )
{
        const IRegion2D mark = region( 954, 130, 954 + MARK, 130 + SPAN );
        const IRegion2D band = fingerBarBand( mark, THICK, NULL );
        const Int all = 400, shown = 6, maxScroll = all - shown;
        const Int thumb = fingerBarThumb( SPAN, shown, all, LEAST );
        CHECK( thumb > SPAN * shown / all );            // a fingertip's grip, longer than the rows' share
        const Int first = 200;
        const IRegion2D grip = fingerBarThumbBox( band, first, shown, all, LEAST );
        CHECK_EQ( grip.hi.y - grip.lo.y, thumb );
        CHECK_EQ( grip.lo.y, band.lo.y + fingerBarTop( first, shown, all, SPAN, thumb ) );

        // taken by its foot, and the finger moves nothing: the list stays where it is, to the row (the two
        // divisions round, as they do on the options screen's bar, which shares this arithmetic)
        const Int taken = grip.hi.y - 1, grab = taken - grip.lo.y;
        const Int held = optionsBarScrollAt( taken, band.lo.y, SPAN, thumb, maxScroll, grab );
        CHECK( held >= first - 1 && held <= first + 1 );
        // taken by its head, and the same: a thumb is held by any part of it
        const Int heldByHead = optionsBarScrollAt( grip.lo.y, band.lo.y, SPAN, thumb, maxScroll, 0 );
        CHECK( heldByHead >= first - 1 && heldByHead <= first + 1 );
        // the drag that follows moves the list with the finger, and both ends are reached
        const Int travel = SPAN - thumb;
        CHECK_EQ( optionsBarScrollAt( taken + travel, band.lo.y, SPAN, thumb, maxScroll, grab ), maxScroll );
        CHECK_EQ( optionsBarScrollAt( taken - travel, band.lo.y, SPAN, thumb, maxScroll, grab ), 0 );
        const Int moved = optionsBarScrollAt( taken + travel / 3, band.lo.y, SPAN, thumb, maxScroll, grab );
        CHECK( moved > first && moved < maxScroll );
        // a press beside the thumb takes the thumb's middle to the finger, so the list jumps to it
        const Int beside = optionsBarScrollAt( band.lo.y + SPAN / 4, band.lo.y, SPAN, thumb, maxScroll, thumb / 2 );
        CHECK( beside > 0 && beside < maxScroll );
        // a list whose every row fits has nowhere to be taken to
        CHECK_EQ( optionsBarScrollAt( band.lo.y + SPAN, band.lo.y, SPAN, SPAN, 0, 0 ), 0 );
}

//-------------------------------------------------------------------------------------------------
int main( void )
{
        the_band_is_a_fingers_wide_about_the_mark();
        the_band_stays_in_its_pane();
        the_thumb_is_the_rows_share_and_a_fingers_grip();
        the_thumb_reaches_both_ends();
        the_thumb_taken_stays_under_the_finger();

        if( s_failures != 0 )
        {
                printf( "%d of %d checks failed\n", s_failures, s_checks );
                return 1;
        }
        printf( "finger bar: %d checks passed\n", s_checks );
        return 0;
}
