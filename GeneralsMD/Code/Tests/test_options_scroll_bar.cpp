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

// FILE: test_options_scroll_bar.cpp ///////////////////////////////////////////////////////////////
//
// The options screen's scroll bar (GameClient/OptionsScrollBar.h), held to what a player asks of a bar:
// the thumb reaches both ends of its track, a press anywhere on the track puts the list where the finger
// is, and a drag that moves the thumb down the screen takes the list towards its foot -- including the
// drag a phone sends, which arrives as the distance the finger moved rather than as a mouse drag.
//
// Built on its own: no engine, no display, no window.
////////////////////////////////////////////////////////////////////////////////////////////////////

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

// a phone's bar: the rows' band of a 1080-high screen is 768 board pixels, the thumb a fingertip's 113
static const Int SPAN = 768;
static const Int LEAST = 113;
static const Int TOP = 186;
// a page four times its body, and one a hundred times
static const Int PAGES[2] = { 2304, 57600 };

//-------------------------------------------------------------------------------------------------
static void thumb_reaches_both_ends( void )
{
        for( int i = 0; i < 2; ++i )
        {
                const Int maxScroll = PAGES[ i ];
                const Int thumb = optionsBarThumb( SPAN, maxScroll, LEAST );
                CHECK( thumb >= LEAST );
                CHECK( thumb <= SPAN );
                CHECK_EQ( optionsBarThumbTop( 0, maxScroll, SPAN, thumb ), 0 );
                CHECK_EQ( optionsBarThumbTop( maxScroll, maxScroll, SPAN, thumb ), SPAN - thumb );
                // never off its track, whatever a page or a drag says
                CHECK_EQ( optionsBarThumbTop( -500, maxScroll, SPAN, thumb ), 0 );
                CHECK_EQ( optionsBarThumbTop( maxScroll * 3, maxScroll, SPAN, thumb ), SPAN - thumb );
        }
        // a thumb is never longer than its track, and a page that fits has the whole track
        CHECK_EQ( optionsBarThumb( 20, 9000, 113 ), 20 );
        CHECK_EQ( optionsBarThumb( SPAN, 0, LEAST ), SPAN );
}

//-------------------------------------------------------------------------------------------------
static void a_press_puts_the_list_under_the_finger( void )
{
        for( int i = 0; i < 2; ++i )
        {
                const Int maxScroll = PAGES[ i ];
                const Int thumb = optionsBarThumb( SPAN, maxScroll, LEAST );
                // the track's top and foot are the list's ends, however long the list is
                CHECK_EQ( optionsBarScrollAt( TOP, TOP, SPAN, thumb, maxScroll, thumb / 2 ), 0 );
                CHECK_EQ( optionsBarScrollAt( TOP + SPAN, TOP, SPAN, thumb, maxScroll, thumb / 2 ), maxScroll );
                // a press in the middle lands in the middle
                const Int middle = optionsBarScrollAt( TOP + SPAN / 2, TOP, SPAN, thumb, maxScroll, thumb / 2 );
                CHECK( middle > maxScroll / 4 && middle < maxScroll * 3 / 4 );
                // a press on the thumb keeps the list where it is, within the pixel the thumb stands on
                const Int scroll = maxScroll / 3;
                const Int thumbTop = TOP + optionsBarThumbTop( scroll, maxScroll, SPAN, thumb );
                const Int again = optionsBarScrollAt( thumbTop + thumb / 2, TOP, SPAN, thumb, maxScroll, thumb / 2 );
                CHECK( again >= scroll - maxScroll / ( SPAN - thumb ) && again <= scroll + maxScroll / ( SPAN - thumb ) );
        }
}

//-------------------------------------------------------------------------------------------------
static void a_drag_down_the_screen_scrolls_towards_the_foot( void )
{
        for( int i = 0; i < 2; ++i )
        {
                const Int maxScroll = PAGES[ i ];
                const Int thumb = optionsBarThumb( SPAN, maxScroll, LEAST );
                const Int travel = SPAN - thumb;
                Int scroll = 0, carry = 0;
                // the finger's way down the track is the list's whole length: the thumb's travel scales it
                for( Int moved = 1; moved <= travel; ++moved )
                        scroll = optionsBarScrollDragged( scroll, 1, maxScroll, SPAN, thumb, &carry );
                CHECK_EQ( scroll, maxScroll );
                // and no further
                CHECK_EQ( optionsBarScrollDragged( scroll, 400, maxScroll, SPAN, thumb, &carry ), maxScroll );
                // up, the same way back to the top
                scroll = maxScroll;
                for( Int moved = 0; moved < travel; ++moved )
                        scroll = optionsBarScrollDragged( scroll, -1, maxScroll, SPAN, thumb, &carry );
                CHECK_EQ( scroll, 0 );
        }
}

//-------------------------------------------------------------------------------------------------
// A long page and a one-pixel step: the fraction has to be carried, or the list never moves at all
static void a_slow_drag_of_a_long_page_still_moves( void )
{
        const Int maxScroll = 57600, thumb = optionsBarThumb( SPAN, maxScroll, LEAST );
        Int scroll = 0, carry = 0;
        for( Int step = 0; step < 10; ++step )
                scroll = optionsBarScrollDragged( scroll, 1, maxScroll, SPAN, thumb, &carry );
        // ten pixels of the thumb's 655 is ten of the track's 768, and the track is the whole page
        const Int want = maxScroll * 10 / ( SPAN - thumb );
        CHECK( scroll >= want - 3 );
        CHECK( scroll <= want + 3 );
}

//-------------------------------------------------------------------------------------------------
// A phone draws a 28 dp track and a thumb is 9 mm across, so a press that missed the strip by a few
// pixels has to start the drag: without that the bar cannot be caught and a long page cannot be taken
// to its foot by hand at all.
static void a_thumb_catches_a_press_wider_than_the_strip( void )
{
        const Int left = 1340, right = 1368;            // the phone's track, 28 board units wide
        const Int reach = 42;                                           // half a 48 dp target the wider way
        // on the strip and the fingertip either side of it is the bar's
        CHECK( optionsBarReach( left, left, right, reach ) );
        CHECK( optionsBarReach( right, left, right, reach ) );
        CHECK( optionsBarReach( left - reach, left, right, reach ) );
        CHECK( optionsBarReach( right + reach, left, right, reach ) );
        CHECK( optionsBarReach( ( left + right ) / 2, left, right, reach ) );
        // past the reach it is the pane's or a row's, and one pixel short of it is still the bar's
        CHECK( !optionsBarReach( left - reach - 1, left, right, reach ) );
        CHECK( !optionsBarReach( right + reach + 1, left, right, reach ) );
        // a bar as wide as a finger needs no slack, and no reach is the strip itself
        CHECK( optionsBarReach( left + 300, left, left + 600, 0 ) );
        CHECK( !optionsBarReach( left - 1, left, left + 600, 0 ) );
        CHECK( optionsBarReach( left - 10, left, right, -5 ) == FALSE );
}

//-------------------------------------------------------------------------------------------------
// A desktop's bar is 4 pixels wide on a 40-row page, and the same rules hold at that size
static void a_thin_desktop_bar_behaves_the_same( void )
{
        const Int span = 822, least = 4, maxScroll = 2196;
        const Int thumb = optionsBarThumb( span, maxScroll, least );
        CHECK( thumb >= least );
        Int scroll = optionsBarScrollAt( TOP + span, TOP, span, thumb, maxScroll, thumb / 2 );
        CHECK_EQ( scroll, maxScroll );
        CHECK_EQ( optionsBarScrollDragged( 0, span - thumb, maxScroll, span, thumb, NULL ), maxScroll );
}

//-------------------------------------------------------------------------------------------------
int main( void )
{
        thumb_reaches_both_ends();
        a_press_puts_the_list_under_the_finger();
        a_drag_down_the_screen_scrolls_towards_the_foot();
        a_slow_drag_of_a_long_page_still_moves();
        a_thin_desktop_bar_behaves_the_same();
        a_thumb_catches_a_press_wider_than_the_strip();

        if( s_failures != 0 )
        {
                printf( "%d of %d checks failed\n", s_failures, s_checks );
                return 1;
        }
        printf( "options scroll bar: %d checks passed\n", s_checks );
        return 0;
}
