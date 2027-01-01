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
// Added 2026 for the Android port; see NOTICE.md and the git history.

// DetailScale.cpp
//
// The ladder, the two dwells, the trial that undoes a step that bought nothing, and the engine's one
// instance.  Ordinary C++ with no engine and no clock: every number it judges comes from the picture it
// is handed, so Tests/test_detail_scale.cpp drives it with a scripted frame time and no display.

#include "Common/DetailScale.h"

#include <stdio.h>
#include <stdlib.h>
#include <string.h>

namespace zh_detail
{

namespace
{

/* The load bands.  A picture arriving more than 5% past the interval this run asked for is a picture the
        * player feels as a slip; a pass already spending 95% of the interval has no room for the next tick's
        * work and will miss the slot, so it is answered before the miss rather than after it.  The way back is
        * a stricter test - on time AND a quarter of the interval spare - so a load sitting on the boundary
        * holds the detail where it is.  What a player calls smooth is a rate that does not wobble. */
const double kOverInterval = 1.05;
const double kNoRoomPass = 0.95;
const double kOnTimeInterval = 1.02;
const double kHeadroomPass = 0.75;

/* Down after a third of a second: a structure collapsing, a texture arriving and a scripted camera cut are
        * all one or two heavy pictures, and a battle that has become too heavy is hundreds of them. */
const double kOverDwellMs = 350.0;

/* Up after three and a half seconds of proven headroom, per step, so the detail does not come back just in
        * time to be taken away again.  Three steps back therefore cost about ten seconds of a quiet map. */
const double kUnderDwellMs = 3500.0;

/* A step is given this long to prove itself before the next is taken, and it has to take at least this much
        * of the frame time away.  A step that did not is given back and never taken again in this match. */
const double kTrialMs = 1500.0;
const double kGain = 0.05;

/* No two changes closer than this, whatever the numbers say. */
const double kMinChangeMs = 500.0;

/* A step up that has to be undone within this long was a probe that failed, and the next one waits twice as
        * long - 3.5 s, 7, 14, 28, a minute - so a machine that can only just not afford the detail is asked
        * less and less often instead of breathing every four seconds. */
const double kMaxUpDwellMs = 60000.0;

/* The smoothing of the two measures: a quarter of each new picture, which is about four pictures to
        * follow a change and long enough that one picture's jitter cannot move a decision on its own. */
const double kSmoothing = 0.25;

/* A picture that took more than twice its slot is clamped to twice it: a load screen, a pause or a
        * breakpoint must not read as an endless overload, and a real 25 pictures a second on a 60 cap must
        * still read as an overload. */
const double kIntervalCeiling = 2.0;

/* How much larger a model's share of the screen is read as, at each step.  1.9 reads a model as covering
        * nearly twice the screen it does, which the camera's own rule answers with a level from about a third
        * further away; the whole-model floor in W3DScene.cpp still keeps every model whole. */
const double s_stepArea[ DETAIL_SCALE_STEPS ] = { 1.00, 1.25, 1.55, 1.90 };

/* The ramp: the area scale walks to its step's value at this much a picture, so a change is a handful of
        * pictures of models getting coarser instead of one picture of every model switching level at once. */
const double kRampPerPicture = 0.02;

inline double clamp_step( int step )
{
        if ( step < 0 )
                return s_stepArea[ 0 ];
        if ( step >= DETAIL_SCALE_STEPS )
                return s_stepArea[ DETAIL_SCALE_STEPS - 1 ];
        return s_stepArea[ step ];
}

}       // namespace

double DetailScale::step_area_scale( int step )
{
        return clamp_step( step );
}

DetailScale::DetailScale( void )
{
        reset( "start" );
}

void DetailScale::reset( const char *why )
{
        m_step = 0;
        m_ceiling = DETAIL_SCALE_STEPS - 1;
        m_area_scale = 1.0;
        m_load = 0.0;
        m_now_ms = 0.0;
        m_since_change_ms = 0.0;
        m_over_ms = 0.0;
        m_under_ms = 0.0;
        m_pass_ewma_ms = 0.0;
        m_interval_ewma_ms = 0.0;
        m_up_dwell_ms = kUnderDwellMs;
        m_probe = false;
        m_trial_end_ms = 0.0;
        m_trial_from = 0;
        m_trial_work_ms = 0.0;
        m_last_reason = why != NULL ? why : "start";
}

double DetailScale::work_ms( void ) const
{
        /* What the picture cost: the pass when the CPU is the limit, the interval when the display or the GPU
                * is.  A present that blocked for a whole slot leaves the pass short, so the larger of the two is
                * the one that says whether the step that was taken helped. */
        return m_interval_ewma_ms > m_pass_ewma_ms ? m_interval_ewma_ms : m_pass_ewma_ms;
}

int DetailScale::note_picture( double pass_ms, double interval_ms, double budget_ms )
{
        if ( pass_ms < 0.0 )
                pass_ms = 0.0;
        if ( interval_ms < 0.0 )
                interval_ms = 0.0;

        if ( budget_ms <= 0.0 )
        {
                /* Nothing in this run has said what a picture should take: no cap and no display to ask
                        * (-noFPSLimit, -turbo, -headless).  There is no miss to judge, so the detail stays where
                        * the player put it and the timers rest. */
                m_over_ms = 0.0;
                m_under_ms = 0.0;
                m_trial_end_ms = 0.0;
                m_last_reason = "no picture rate to hold";
                ramp();
                return m_step;
        }

        m_now_ms += budget_ms;

        m_pass_ewma_ms = m_pass_ewma_ms <= 0.0 ? pass_ms : m_pass_ewma_ms + ( pass_ms - m_pass_ewma_ms ) * kSmoothing;
        if ( interval_ms > 0.0 )
        {
                const double capped = interval_ms > budget_ms * kIntervalCeiling ? budget_ms * kIntervalCeiling : interval_ms;
                m_interval_ewma_ms = m_interval_ewma_ms <= 0.0 ? capped
                        : m_interval_ewma_ms + ( capped - m_interval_ewma_ms ) * kSmoothing;
        }

        const bool over = ( m_interval_ewma_ms > 0.0 && m_interval_ewma_ms > budget_ms * kOverInterval )
                || m_pass_ewma_ms > budget_ms * kNoRoomPass;
        const bool under = m_interval_ewma_ms > 0.0 && m_interval_ewma_ms <= budget_ms * kOnTimeInterval
                && m_pass_ewma_ms < budget_ms * kHeadroomPass;

        if ( over )
        {
                m_over_ms += budget_ms;
                m_under_ms = 0.0;
        }
        else if ( under )
        {
                m_under_ms += budget_ms;
                m_over_ms = 0.0;
        }
        else
        {
                m_over_ms = 0.0;
                m_under_ms = 0.0;
        }

        m_since_change_ms += budget_ms;

        /* A step up that is still drawn after the time a trial takes has proved itself, and the next probe
                * needs only the normal wait again. */
        if ( m_probe && m_since_change_ms >= kTrialMs )
        {
                m_probe = false;
                m_up_dwell_ms = kUnderDwellMs;
        }

        const double work = work_ms();
        m_load = work / budget_ms;

        /* A step on trial is judged before anything else can happen: the question it asks is whether the
                * picture got cheaper *because* of the step, which is the only thing that tells a detail-bound
                * frame from a logic-bound one. */
        if ( m_trial_end_ms > 0.0 && m_now_ms >= m_trial_end_ms )
        {
                const double gain = m_trial_work_ms > 0.0 ? ( m_trial_work_ms - work ) / m_trial_work_ms : 0.0;
                m_trial_end_ms = 0.0;
                if ( gain < kGain )
                {
                        m_ceiling = m_trial_from;
                        m_step = m_trial_from;
                        m_since_change_ms = 0.0;
                        m_over_ms = 0.0;
                        m_last_reason = "the step bought nothing, so the detail came back";
                }
        }

        if ( m_trial_end_ms <= 0.0 && m_step < m_ceiling && m_over_ms >= kOverDwellMs
                        && m_since_change_ms >= kMinChangeMs )
                step_down();
        else if ( m_step > 0 && m_under_ms >= m_up_dwell_ms && m_since_change_ms >= kMinChangeMs )
                step_up();

        ramp();
        return m_step;
}

void DetailScale::step_down( void )
{
        /* A step down that undoes a step up is not an attempt at the picture: it is the answer to a probe
                * that failed, so it is not put on trial - the trial would only conclude that the step it just
                * took bought nothing and give up on that step for the rest of the match. */
        const bool retraction = m_probe && m_since_change_ms < kTrialMs;
        m_probe = false;
        if ( retraction )
        {
                m_up_dwell_ms = m_up_dwell_ms * 2.0 > kMaxUpDwellMs ? kMaxUpDwellMs : m_up_dwell_ms * 2.0;
                m_trial_end_ms = 0.0;
        }
        else
        {
                m_trial_from = m_step;
                m_trial_work_ms = work_ms();
                m_trial_end_ms = m_now_ms + kTrialMs;
        }
        ++m_step;
        m_since_change_ms = 0.0;
        m_over_ms = 0.0;
        m_under_ms = 0.0;
        m_last_reason = retraction ? "the step up did not hold" : "the picture rate was missed";
}

void DetailScale::step_up( void )
{
        --m_step;
        m_probe = true;
        m_since_change_ms = 0.0;
        m_over_ms = 0.0;
        m_under_ms = 0.0;
        m_trial_end_ms = 0.0;
        m_last_reason = "the picture rate held";
}

void DetailScale::ramp( void )
{
        const double target = clamp_step( m_step );
        if ( m_area_scale < target )
        {
                m_area_scale += kRampPerPicture;
                if ( m_area_scale > target )
                        m_area_scale = target;
        }
        else if ( m_area_scale > target )
        {
                m_area_scale -= kRampPerPicture;
                if ( m_area_scale < target )
                        m_area_scale = target;
        }
}

void DetailScale::describe( char *out, size_t size ) const
{
        if ( out == NULL || size == 0 )
                return;
        const int particle = m_step;
        char ceiling[ 64 ];
        ceiling[ 0 ] = 0;
        if ( m_ceiling < DETAIL_SCALE_STEPS - 1 )
                snprintf( ceiling, sizeof( ceiling ), ", and no coarser than step %d in this match", m_ceiling );
        snprintf( out, size, "step %d of %d (model area %.2fx, %d particle level%s down), load %.2fx of the slot%s, %s",
                m_step, DETAIL_SCALE_STEPS - 1, m_area_scale, particle, particle == 1 ? "" : "s",
                m_load, ceiling, m_last_reason );
}

}       // namespace zh_detail

/* ---------------------------------------------------------------------------------------------------
        * The engine's instance and the switch. */

namespace
{

void (*s_log)( const char *line ) = NULL;

}       // namespace

zh_detail::DetailScale &DetailScale_Engine( void )
{
        static zh_detail::DetailScale scale;
        return scale;
}

void DetailScale_SetLog( void (*log)( const char *line ) )
{
        s_log = log;
}

bool DetailScale_Enabled( void )
{
        /* ZH_DETAIL_SCALE=0 restores "the player decides": the ladder then never leaves its first step and
                * the area scale stays at 1.0, so every model draws the level the camera asks for. */
        static int enabled = -1;
        if ( enabled < 0 )
        {
                const char *asked = getenv( "ZH_DETAIL_SCALE" );
                enabled = ( asked != NULL && asked[ 0 ] == '0' && asked[ 1 ] == 0 ) ? 0 : 1;
        }
        return enabled != 0;
}

void DetailScale_NotePicture( double pass_ms, double interval_ms, double budget_ms )
{
        if ( !DetailScale_Enabled() )
                return;
        zh_detail::DetailScale &scale = DetailScale_Engine();
        const int before = scale.step();
        const int after = scale.note_picture( pass_ms, interval_ms, budget_ms );
        if ( after != before && s_log != NULL )
        {
                char line[ 320 ];
                char what[ 256 ];
                scale.describe( what, sizeof( what ) );
                snprintf( line, sizeof( line ), "DETAIL: %s\n", what );
                s_log( line );
        }
}

void DetailScale_Reset( const char *why )
{
        DetailScale_Engine().reset( why );
}
