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

// AdaptiveDetailGovernor.cpp
//
// The ladder, the two dwells, the trial that undoes a step which bought nothing, and the engine's one
// instance.  Ordinary C++ with no engine, no clock and no GPU: every number it judges comes from the
// picture it is handed, so Tests/test_adaptive_detail_governor.cpp drives it with a scripted frame time
// and no display.

#include "Common/AdaptiveDetailGovernor.h"

#include <cmath>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

namespace zh_adaptive_detail
{

namespace
{

/* The load bands.  A picture arriving more than 5% past the interval this run asked for is a picture the
 * player feels as a slip; a pass already spending 95% of the interval has no room for the next tick's
 * work and will miss the slot, so it is answered before the miss rather than after it.  The way back is a
 * stricter test - on time AND a quarter of the interval spare - so a load sitting on the boundary holds
 * the detail where it is.  What a player calls smooth is a rate that does not wobble. */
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
 * long - 3.5 s, 7, 14, 28, a minute - so a machine that can only just not afford the detail is asked less
 * and less often instead of breathing every four seconds. */
const double kMaxUpDwellMs = 60000.0;

/* The smoothing of the two measures: a quarter of each new picture, which is about four pictures to follow
 * a change and long enough that one picture's jitter cannot move a decision on its own. */
const double kSmoothing = 0.25;

/* The crowd, which is the leading measure: what the picture is about to carry rather than what it just did.
 * A crowd the picture was comfortable with is this machine's capacity at the step it is drawn with; a crowd
 * past it, while the pass already spends this much of the slot, is a miss that has not happened yet and is
 * answered in two pictures rather than a third of a second.  Fewer objects than the floor is not a crowd -
 * an empty map proves nothing about a full one - and a crowd on its own never takes detail away: the
 * picture has to be spending the slot to be believed. */
const double kCrowdSmoothing = 0.25;
const double kCrowdMargin = 1.15;
const double kCrowdPressure = 0.85;
const double kCrowdDwellMs = 120.0;
const int kCrowdFloor = 8;

/* A single picture is never read as more than this many slots.  One hitch - a structure collapsing, a map
 * loading under a match, a breakpoint, a display made again - is bounded by it: a stalled picture moves the
 * quarter-smoothed mean by at most a quarter of this cap, which the over and no-room tests then forget in
 * about four pictures, far inside the dwell that would take a step.  Without the cap a sixty-second stall
 * would sit above the load test for a third of a second and be answered with a step down for a load no
 * coarser model can help with.  It is deliberately well above any real overload, so that a picture at eight
 * times its slot and one at six are still told apart by the trial that decides whether a step is kept. */
const double kSampleCeiling = 10.0;

/* How much larger a model's share of the screen is read as, at each step.  1.9 reads a model as covering
 * nearly twice the screen it does, which the camera's own rule answers with a level from about a third
 * further away; the whole-model floor in W3DScene.cpp still keeps every model whole. */
const double s_stepArea[ ADAPTIVE_DETAIL_STEPS ] = { 1.00, 1.25, 1.55, 1.90 };

/* The ramp: the area scale walks to its step's value at this much a picture, so a change is a handful of
 * pictures of models getting coarser instead of one picture of every model switching level at once. */
const double kRampPerPicture = 0.02;

inline double clamp_step( int step )
{
        if ( step < 0 )
                return s_stepArea[ 0 ];
        if ( step >= ADAPTIVE_DETAIL_STEPS )
                return s_stepArea[ ADAPTIVE_DETAIL_STEPS - 1 ];
        return s_stepArea[ step ];
}

}       // namespace

double AdaptiveDetailGovernor::step_area_scale( int step )
{
        return clamp_step( step );
}

AdaptiveDetailGovernor::AdaptiveDetailGovernor( void )
        : m_backend( NULL )
{
        reset( "start" );
}

void AdaptiveDetailGovernor::reset( const char *why )
{
        m_step = 0;
        m_ceiling = ADAPTIVE_DETAIL_MAX_STEP;
        m_area_scale = 1.0;
        m_load = 0.0;
        m_rejected = 0u;
        m_now_ms = 0.0;
        m_since_change_ms = 0.0;
        m_over_ms = 0.0;
        m_under_ms = 0.0;
        m_budget_ms = 0.0;
        m_elapsed_ms = 0.0;
        m_pass_ms = 0.0;
        m_interval_ms = 0.0;
        m_have_pass = false;
        m_pass_ewma_ms = 0.0;
        m_interval_ewma_ms = 0.0;
        m_raw_work_ewma_ms = 0.0;
        m_crowd_known = false;
        m_crowd_raw = -1;
        m_crowd = 0.0;
        for ( int step = 0; step < ADAPTIVE_DETAIL_STEPS; ++step )
                m_capacity[ step ] = 0.0;
        m_crowd_ms = 0.0;
        m_stable_crowd = 0.0;
        m_stable_ms = 0.0;
        m_up_dwell_ms = kUnderDwellMs;
        m_probe = false;
        m_trial_end_ms = 0.0;
        m_trial_from = 0;
        m_trial_work_ms = 0.0;
        m_trial_gain = 0.0;
        m_trial_name = "none";
        m_trigger = why != NULL ? why : "start";
        m_recovery = "idle";
}

void AdaptiveDetailGovernor::suspend( const char *why )
{
        /* A picture nobody is watching is not evidence in either direction: it neither adds to the time the
         * picture has been missing its slot nor to the time it has had room to spare.  The step is untouched,
         * and so is a trial - a paused match does not prove a step, and it does not disprove one either. */
        m_over_ms = 0.0;
        m_under_ms = 0.0;
        m_crowd_ms = 0.0;
        m_stable_ms = 0.0;
        m_trigger = why != NULL && why[ 0 ] != 0 ? why : "suspended";
}

void AdaptiveDetailGovernor::note_crowd( int drawn )
{
        m_crowd_raw = drawn;
        m_crowd_known = drawn >= 0;
        if ( !m_crowd_known )
        {
                m_crowd = 0.0;
                m_crowd_ms = 0.0;
                m_stable_ms = 0.0;
                m_stable_crowd = 0.0;
        }
}

bool AdaptiveDetailGovernor::crowded_at( int step ) const
{
        /* Below the floor there is nothing to judge: a skirmish of six units on an empty map is not the crowd
         * that makes a picture late, and learning a capacity from it would make every later picture look
         * crowded.  A step this machine has never been comfortable at answers 'no', so an unlearned step never
         * blocks the way back up - the frame time decides that one, as it did before there was a crowd. */
        if ( !m_crowd_known || step < 0 || step >= ADAPTIVE_DETAIL_STEPS )
                return false;
        if ( m_capacity[ step ] < (double)kCrowdFloor )
                return false;
        return m_crowd > m_capacity[ step ] * kCrowdMargin;
}

bool AdaptiveDetailGovernor::crowded( void ) const
{
        return crowded_at( m_step );
}

double AdaptiveDetailGovernor::work_ms( void ) const
{
        /* What the picture cost: the pass when the CPU is the limit, the interval when the display or the GPU
         * is.  A present that blocked for a whole slot leaves the pass short, so the larger of the two is the
         * one that says whether the step that was taken helped.  A pass the pacer never measured (an uncapped
         * run measures none) is not a cost of zero, it is no answer, and then only the interval speaks. */
        const double pass = m_have_pass ? m_pass_ewma_ms : 0.0;
        return m_interval_ewma_ms > pass ? m_interval_ewma_ms : pass;
}

int AdaptiveDetailGovernor::note_picture( double pass_ms, double interval_ms, double budget_ms )
{
        m_budget_ms = budget_ms;
        m_pass_ms = pass_ms;
        m_interval_ms = interval_ms;

        if ( !std::isfinite( budget_ms ) || budget_ms <= 0.0 )
        {
                /* Nothing in this run has said what a picture should take: no cap and no display to ask
                 * (-noFPSLimit, -turbo, -headless).  There is no miss to judge, so the detail stays where the
                 * player put it, the timers rest, and a step that was on trial is not judged on no evidence. */
                m_have_pass = false;
                m_over_ms = 0.0;
                m_under_ms = 0.0;
                m_trial_end_ms = 0.0;
                m_trial_name = "none";
                m_trigger = "held_no_budget";
                ramp();
                refresh_recovery();
                return m_step;
        }

        /* A sample nobody measured - a NaN, an infinity, a negative time - is not a slow picture, it is no
         * picture: it is dropped whole, because a clock that lied must not walk the ladder in either
         * direction. */
        if ( !std::isfinite( pass_ms ) || pass_ms < 0.0 || !std::isfinite( interval_ms ) || interval_ms < 0.0 )
        {
                m_have_pass = false;
                m_trigger = "invalid_sample";
                refresh_recovery();
                return m_step;
        }

        const double most = budget_ms * kSampleCeiling;
        const double pass_used = pass_ms > most ? most : pass_ms;
        const double interval_used = interval_ms > most ? most : interval_ms;

        /* How much time this picture spends in the dwells below: the real time it took, and never more than
         * one slot of it.  The real time matters because the dwells are durations a player feels - a run at
         * two hundred pictures a second must reach a 350 ms dwell in 350 ms, not in the 105 ms twenty-one
         * nominal slots would take.  The cap matters just as much: one hitch - a structure collapsing, a
         * breakpoint, a map load - must not be able to spend a dwell on its own, so a picture that overran
         * its slot counts that slot and no more.  The interval is the pacer's monotonic clock, never the
         * simulation's.  A picture the pacer measured no interval for counts the budget. */
        const double elapsed = interval_used > 0.0 && interval_used < budget_ms ? interval_used : budget_ms;
        m_elapsed_ms = elapsed;
        m_now_ms += elapsed;

        if ( m_crowd_known && m_crowd_raw >= 0 )
                m_crowd = m_crowd <= 0.0 ? (double)m_crowd_raw
                        : m_crowd + ( (double)m_crowd_raw - m_crowd ) * kCrowdSmoothing;

        m_have_pass = pass_used > 0.0;
        if ( m_have_pass )
                m_pass_ewma_ms = m_pass_ewma_ms <= 0.0 ? pass_used : m_pass_ewma_ms + ( pass_used - m_pass_ewma_ms ) * kSmoothing;
        if ( interval_used > 0.0 )
                m_interval_ewma_ms = m_interval_ewma_ms <= 0.0 ? interval_used
                        : m_interval_ewma_ms + ( interval_used - m_interval_ewma_ms ) * kSmoothing;

        const bool late = m_interval_ewma_ms > 0.0 && m_interval_ewma_ms > budget_ms * kOverInterval;
        const bool no_room = m_have_pass && m_pass_ewma_ms > budget_ms * kNoRoomPass;
        const bool over = late || no_room;
        const bool on_time = m_interval_ewma_ms > 0.0 && m_interval_ewma_ms <= budget_ms * kOnTimeInterval;
        const bool under = on_time && ( !m_have_pass || m_pass_ewma_ms < budget_ms * kHeadroomPass );

        if ( over )
        {
                m_over_ms += elapsed;
                m_under_ms = 0.0;
        }
        else if ( under )
        {
                m_under_ms += elapsed;
                m_over_ms = 0.0;
                /* The picture had a quarter of the slot spare: whatever crowd it was drawn with, this machine
                 * carried it, so that crowd is the capacity at this step.  Two things keep the lesson honest.  It
                 * has to be a real crowd, or an empty map teaches a capacity of six; and the crowd has to have
                 * been the same crowd, within a tenth, for as long as a trial takes - a crowd arriving takes a
                 * few pictures to cost anything, and a capacity learned during that moment is a capacity learned
                 * from a picture that was about to stop being comfortable. */
                if ( m_crowd_known && m_crowd >= (double)kCrowdFloor )
                {
                        if ( m_stable_crowd <= 0.0 || m_crowd > m_stable_crowd * 1.1 || m_crowd < m_stable_crowd * 0.9 )
                        {
                                m_stable_crowd = m_crowd;
                                m_stable_ms = 0.0;
                        }
                        else
                                m_stable_ms += elapsed;

                        if ( m_stable_ms >= kTrialMs )
                        {
                                double &carried = m_capacity[ m_step ];
                                carried = carried <= 0.0 ? m_crowd
                                        : carried + ( m_crowd - carried ) * kCrowdSmoothing;
                        }
                }
                else
                {
                        m_stable_crowd = 0.0;
                        m_stable_ms = 0.0;
                }
        }
        else
        {
                m_over_ms = 0.0;
                m_under_ms = 0.0;
                m_stable_crowd = 0.0;
                m_stable_ms = 0.0;
        }

        m_since_change_ms += elapsed;

        /* A step up that is still drawn after the time a trial takes has proved itself, and the next probe
         * needs only the normal wait again. */
        if ( m_probe && m_since_change_ms >= kTrialMs )
        {
                m_probe = false;
                m_up_dwell_ms = kUnderDwellMs;
        }

        /* The trial's own measure: this picture's cost as it was, not as the cap read it.  A picture at
         * twelve slots and one at eleven are different pictures, and the step that took 8% off one of them is
         * worth keeping even though both are clamped for the band tests above. */
        const double raw_work = pass_ms > interval_ms ? pass_ms : interval_ms;
        m_raw_work_ewma_ms = m_raw_work_ewma_ms <= 0.0 ? raw_work
                : m_raw_work_ewma_ms + ( raw_work - m_raw_work_ewma_ms ) * kSmoothing;

        m_load = work_ms() / budget_ms;

        /* A step on trial is judged before anything else can happen: the question it asks is whether the
         * picture got cheaper *because* of the step, which is the only thing that tells a detail-bound frame
         * from a logic-bound one. */
        if ( m_trial_end_ms > 0.0 && m_now_ms >= m_trial_end_ms )
        {
                const double work = m_raw_work_ewma_ms;
                m_trial_gain = m_trial_work_ms > 0.0 ? ( m_trial_work_ms - work ) / m_trial_work_ms : 0.0;
                m_trial_end_ms = 0.0;
                if ( m_trial_gain < kGain )
                {
                        m_ceiling = m_trial_from;
                        m_step = m_trial_from;
                        if ( m_trial_from + 1 <= ADAPTIVE_DETAIL_MAX_STEP )
                                m_rejected |= 1u << ( m_trial_from + 1 );
                        m_since_change_ms = 0.0;
                        m_over_ms = 0.0;
                        m_trial_name = "retracted";
                        m_trigger = "step_bought_nothing";
                }
                else
                        m_trial_name = "kept";
        }

        /* The crowd's own timer: the slot is not spent yet, but this machine has already been shown not to
         * carry this many objects at this step, and the pass has most of the slot in use.  It is the same
         * decision the frame time would make two hundred milliseconds later, made before the stutter. */
        const bool pressed = crowded() && m_have_pass && m_pass_ewma_ms > budget_ms * kCrowdPressure;
        if ( pressed )
                m_crowd_ms += elapsed;
        else
                m_crowd_ms = 0.0;

        if ( m_trial_end_ms <= 0.0 && m_step < m_ceiling && m_since_change_ms >= kMinChangeMs
                        && ( m_over_ms >= kOverDwellMs || m_crowd_ms >= kCrowdDwellMs ) )
                step_down( m_over_ms >= kOverDwellMs ? ( late ? "frame_over_budget" : "pass_has_no_room" )
                        : "crowd_pressed", m_over_ms < kOverDwellMs );
        /* The way up asks the finer step's own capacity, not this one's: the picture is comfortable here
         * *because* the step was taken, and the question is whether it would still be comfortable one step
         * finer with this crowd on screen.  A crowd that has thinned back to that is the balance the detail
         * may come back at - and the wait is earned from the moment it thins, not from the quiet pictures that
         * were only quiet because the coarser step was being drawn. */
        else if ( m_step > 0 && m_since_change_ms >= kMinChangeMs )
        {
                if ( crowded_at( m_step - 1 ) )
                        m_under_ms = 0.0;
                else if ( m_under_ms >= m_up_dwell_ms )
                        step_up();
        }

        ramp();
        refresh_recovery();
        return m_step;
}

void AdaptiveDetailGovernor::step_down( const char *trigger, bool prediction )
{
        /* A step down that undoes a step up is not an attempt at the picture: it is the answer to a probe that
         * failed, so it is not put on trial - the trial would only conclude that the step it just took bought
         * nothing and give up on that step for the rest of the match.  A step the crowd asked for is not put on
         * trial either, and for the same reason: it was taken before the picture missed anything, so there is
         * no miss for it to have removed, and a trial would read its own success - a picture that stayed on
         * time - as a step that bought nothing and undo it. */
        const bool retraction = m_probe && m_since_change_ms < kTrialMs;
        m_probe = false;
        if ( retraction )
                m_up_dwell_ms = m_up_dwell_ms * 2.0 > kMaxUpDwellMs ? kMaxUpDwellMs : m_up_dwell_ms * 2.0;
        if ( retraction || prediction )
        {
                m_trial_end_ms = 0.0;
                m_trial_name = "none";
        }
        else
        {
                m_trial_from = m_step;
                m_trial_work_ms = m_raw_work_ewma_ms;
                m_trial_end_ms = m_now_ms + kTrialMs;
                m_trial_gain = 0.0;
                m_trial_name = "running";
        }
        ++m_step;
        m_since_change_ms = 0.0;
        m_over_ms = 0.0;
        m_under_ms = 0.0;
        m_crowd_ms = 0.0;
        m_trigger = retraction ? "step_up_did_not_hold" : trigger;
}

void AdaptiveDetailGovernor::step_up( void )
{
        --m_step;
        m_probe = true;
        m_since_change_ms = 0.0;
        m_over_ms = 0.0;
        m_under_ms = 0.0;
        m_crowd_ms = 0.0;
        m_trial_end_ms = 0.0;
        m_trial_name = "probe";
        m_trigger = "recovered";
}

void AdaptiveDetailGovernor::ramp( void )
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

void AdaptiveDetailGovernor::refresh_recovery( void )
{
        if ( m_probe )
                m_recovery = "probe";
        else if ( m_step > 0 )
                m_recovery = m_up_dwell_ms > kUnderDwellMs ? "backed_off" : "waiting";
        else
                m_recovery = "idle";
}

const char *AdaptiveDetailGovernor::decision_name( void ) const
{
        /* The trigger says why; this says what.  A step down has three reasons (a missed slot, a pass with no
         * room, a crowd this machine does not carry) and one outcome, so the outcome is what a reader of the
         * log needs first. */
        if ( m_trigger == NULL )
                return "held";
        if ( strcmp( m_trigger, "recovered" ) == 0 )
                return "step_up";
        if ( strcmp( m_trigger, "step_bought_nothing" ) == 0 )
                return "rejected";
        if ( strcmp( m_trigger, "frame_over_budget" ) == 0 || strcmp( m_trigger, "pass_has_no_room" ) == 0
                        || strcmp( m_trigger, "crowd_pressed" ) == 0 )
                return "step_down";
        if ( strcmp( m_trigger, "step_up_did_not_hold" ) == 0 )
                return "step_down";
        if ( strcmp( m_trigger, "display_reset" ) == 0 || strcmp( m_trigger, "start" ) == 0 )
                return "reset";
        return "held";
}

void AdaptiveDetailGovernor::describe( char *out, size_t size ) const
{
        if ( out == NULL || size == 0 )
                return;

        char rejected[ 32 ];
        rejected[ 0 ] = 0;
        if ( m_rejected == 0u )
                snprintf( rejected, sizeof( rejected ), "none" );
        else
        {
                size_t at = 0;
                for ( int step = 0; step <= ADAPTIVE_DETAIL_MAX_STEP && at + 4 < sizeof( rejected ); ++step )
                {
                        if ( ( m_rejected & ( 1u << step ) ) == 0 )
                                continue;
                        at += (size_t)snprintf( rejected + at, sizeof( rejected ) - at, "%s%d", at > 0 ? "," : "", step );
                }
        }

        /* The particle level is the game's own (see the header for why one knob cannot be split into the
         * effects a player reads a battle by and the dust that decorates it).  It is named in the line so a
         * report of a match never leaves the reader guessing what moved and what did not. */
        /* The crowd is named only when a scene handed one over, so a run without one logs exactly what it
         * logged before the crowd existed. */
        char crowd[ 48 ];
        crowd[ 0 ] = 0;
        if ( m_crowd_known )
                snprintf( crowd, sizeof( crowd ), "crowd=%d/%d ", (int)m_crowd, (int)m_capacity[ m_step ] );

        /* The safety line: which domain decided, what it decided, and why.  Written on a change of step only
         * (the caller decides that), so a report of a match has one line per decision and no per-picture
         * logging at all - and it is built in a stack buffer, so the hot path allocates nothing. */
        snprintf( out, size,
                "[ADAPTIVE-DETAIL] domain=rendering decision=%s reason=%s backend=%s step=%d/%d model_scale=%.2f "
                "particles=held load=%.2f budget_ms=%.2f interval_ms=%.2f elapsed_ms=%.2f pass_ms=%.2f %s"
                "trial=%s gain=%.2f rejected_steps=%s recovery=%s up_dwell_ms=%.0f",
                decision_name(), m_trigger, m_backend != NULL ? m_backend : "unknown", m_step,
                ADAPTIVE_DETAIL_MAX_STEP, m_area_scale, m_load, m_budget_ms, m_interval_ms, m_elapsed_ms,
                m_pass_ms, crowd, m_trial_name, m_trial_gain, rejected, m_recovery, m_up_dwell_ms );
}

}       // namespace zh_adaptive_detail

/* ---------------------------------------------------------------------------------------------------
 * The engine's instance and the switch. */

namespace
{

void (*s_log)( const char *line ) = NULL;

}       // namespace

zh_adaptive_detail::AdaptiveDetailGovernor &AdaptiveDetail_Engine( void )
{
        static zh_adaptive_detail::AdaptiveDetailGovernor governor;
        return governor;
}

void AdaptiveDetail_SetLog( void (*log)( const char *line ) )
{
        s_log = log;
}

void AdaptiveDetail_SetBackend( const char *name )
{
        AdaptiveDetail_Engine().set_backend( name );
}

bool AdaptiveDetail_EnabledForEnvironment( const char *value, const char *legacy )
{
        /* "0" is the off switch, and the older ZH_DETAIL_SCALE=0 stays a switch too, so a report or a script
         * written against the first name keeps working. */
        const bool off = ( value != NULL && value[ 0 ] == '0' && value[ 1 ] == 0 )
                        || ( legacy != NULL && legacy[ 0 ] == '0' && legacy[ 1 ] == 0 );
        return !off;
}

bool AdaptiveDetail_Enabled( void )
{
        /* Read once, so a whole run agrees with itself. */
        static int enabled = -1;
        if ( enabled < 0 )
                enabled = AdaptiveDetail_EnabledForEnvironment( getenv( "ZH_ADAPTIVE_DETAIL" ), getenv( "ZH_DETAIL_SCALE" ) ) ? 1 : 0;
        return enabled != 0;
}

void AdaptiveDetail_NoteCrowd( int drawn )
{
        if ( !AdaptiveDetail_Enabled() )
                return;
        AdaptiveDetail_Engine().note_crowd( drawn );
}

void AdaptiveDetail_NotePicture( double pass_ms, double interval_ms, double budget_ms )
{
        if ( !AdaptiveDetail_Enabled() )
                return;
        zh_adaptive_detail::AdaptiveDetailGovernor &governor = AdaptiveDetail_Engine();
        const int before = governor.step();
        const int after = governor.note_picture( pass_ms, interval_ms, budget_ms );
        if ( after != before && s_log != NULL )
        {
                char what[ 400 ];
                char line[ 512 ];
                governor.describe( what, sizeof( what ) );
                snprintf( line, sizeof( line ), "%s\n", what );
                s_log( line );
        }
}

void AdaptiveDetail_Suspend( const char *why )
{
        if ( !AdaptiveDetail_Enabled() )
                return;
        AdaptiveDetail_Engine().suspend( why );
}

void AdaptiveDetail_Reset( const char *why )
{
        AdaptiveDetail_Engine().reset( why != NULL ? why : "reset" );
}
