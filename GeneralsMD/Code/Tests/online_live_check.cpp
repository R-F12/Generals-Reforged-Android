/*
**      Command & Conquer Generals Zero Hour(tm)
**      Copyright 2025 Electronic Arts Inc.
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

// FILE: online_live_check.cpp ////////////////////////////////////////////////////////////////////
// Desc:   This build's own OnlineConnection against the real service, on the wire.
//
//         Run by run_online_live_check.sh, which finds the server, builds mbedtls and this file.
//         Nothing here is part of the game and CMake does not build it: it needs the network, so it
//         is a check a person runs, not one a workflow runs on every push.  It opens one connection
//         at a time and sends a handful of lines - the greeting, a ping, and, only with --login or
//         --files, one sign-in that is meant to be refused.
//
//         hello -> welcome is the handshake the lobby starts with, and the welcome is read the way
//         OnlinePeer reads it, so a field that moved is caught here rather than on a phone.
//
//         --files sends the tree's own install files, as InstallFiles hashes them (the .ini rules
//         under Data, CRLF as the app ships them), and requires the service not to refuse one: the
//         data this tree ships has to be data its release ships, and a stale copy of one INI ends
//         every sign-in with auth.fail code="files" naming it.
//
// Usage: online_live_check <host> <port> <version> [--fallback] [--login] [--files <Data folder>]
// Exit:  0 every check passed, 1 one failed, 2 usage.

#include "Common/InstallFiles.h"
#include "GameNetwork/Online/OnlineConnection.h"
#include "sha256.h"

#include <algorithm>
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <dirent.h>
#include <string>
#include <sys/stat.h>
#include <thread>
#include <vector>

namespace
{
int failures = 0;

void ok( const std::string &text )    { printf( "ok: %s\n", text.c_str() ); }
void note( const std::string &text )  { printf( "note: %s\n", text.c_str() ); }
void fail( const std::string &text )  { printf( "FAIL: %s\n", text.c_str() ); ++failures; }

long long nowMS( void )
{
	return std::chrono::duration_cast<std::chrono::milliseconds>(
		std::chrono::steady_clock::now().time_since_epoch() ).count();
}

/* OnlineHelloLine's line, field for field.  The CRCs are 0 because this check owns no install; the
   service takes the greeting and checks the version and the file list later, at the login. */
OnlineMessage helloLine( const char *version )
{
	OnlineMessage hello;
	hello.setString( "t", "hello" ).setInt( "exe", 0 ).setInt( "ini", 0 ).setString( "ver", version );
	hello.setInt( "proto", 2 );
	hello.setInt( "files", 1 );
	hello.setInt( "notice", 1 );
	hello.setInt( "speedask", 1 );
	hello.setInt( "accept", 1 );
	hello.setInt( "friends", 1 );
	hello.setInt( "teamai", 1 );
	hello.setInt( "names", 1 );
	hello.setInt( "xp", 1 );
	hello.setInt( "clan", 1 );
	hello.setString( "plat", "A" );
	return hello;
}

/* The next line of this type, or false when it does not come within ms or the connection ends. */
bool waitFor( OnlineConnection &connection, const char *type, OnlineMessage &out, int ms )
{
	const long long deadline = nowMS() + ms;
	while (nowMS() < deadline)
	{
		OnlineMessage line;
		while (connection.receive( line ))
		{
			if (line.type() == type)
			{
				out = line;
				return true;
			}
		}
		if (connection.state() == OnlineConnection::CLOSED)
			return false;
		std::this_thread::sleep_for( std::chrono::milliseconds( 20 ) );
	}
	return false;
}

/* Connect, greet, and wait for the welcome.  ms is the whole round trip, as a player waits it; why
   says what went wrong, so a caller that expects a failure can tell a refusal from a bad answer. */
bool greet( OnlineConnection &connection, const char *host, unsigned short port, unsigned short fallback,
		const char *version, OnlineMessage &welcome, long long &ms, std::string &why )
{
	const std::string where = std::string( host ) + ":" + std::to_string( port );
	const long long started = nowMS();
	if (!connection.connect( host, port, OnlineConnection::defaultRoots(), fallback ))
	{
		why = "connect " + where + ": " + connection.error();
		return false;
	}
	OnlineMessage hello = helloLine( version );
	std::string line;
	if (!hello.toLine( line ))
	{
		why = "the hello does not serialise";
		return false;
	}
	if (!connection.send( hello ))
	{
		why = "send to " + where + ": " + connection.error();
		return false;
	}
	if (!waitFor( connection, "welcome", welcome, 15000 ))
	{
		if (connection.state() == OnlineConnection::CLOSED)
		{
			why = "the connection to " + where + " ended";
			if (!connection.error().empty())
				why += ": " + connection.error();
		}
		else
		{
			why = "no welcome from " + where + " in 15 s";
		}
		return false;
	}
	ms = nowMS() - started;
	return true;
}

/* The fallback the .cpp documents: a port the network will not let through, then the next one on
   the same host.  soft makes a refusal a note - a server that does not answer on 443 is the
   server's business, and the branch itself is covered by the hard check on the service's own port. */
void checkFallback( const char *host, unsigned short fallback, const char *version, bool soft )
{
	OnlineConnection connection;
	OnlineMessage welcome;
	long long ms = 0;
	std::string why;
	// 1 is refused everywhere, so the first attempt fails on the socket and the second is the fallback
	const bool welcomed = greet( connection, host, 1, fallback, version, welcome, ms, why );
	connection.close();
	const std::string path = std::string( "a refused port, then " ) + host + ":" + std::to_string( fallback );
	if (welcomed)
		ok( path + " answers the greeting (" + std::to_string( ms ) + " ms)" );
	else if (soft)
		note( path + " did not answer (" + why + ")" );
	else
		fail( path + ": " + why );
}

/* The login path, without an account: an empty file list and a password that is wrong.  The service
   must answer with a code from its table, not drop the connection - a dropped connection is what a
   client that speaks the wrong contract sees. */
void checkLogin( OnlineConnection &connection )
{
	OnlineMessage files;
	files.setString( "t", "files" ).setInt( "seq", 0 ).setInt( "last", 1 );
	files.setStrings( "paths", std::vector<std::string>() ).setStrings( "hashes", std::vector<std::string>() );
	OnlineMessage login;
	login.setString( "t", "login" ).setString( "email", "live-check@example.invalid" )
		.setString( "pass", "not-a-password" );
	if (!connection.send( files ) || !connection.send( login ))
	{
		fail( std::string( "the login probe did not go out: " ) + connection.error() );
		return;
	}
	OnlineMessage refusal;
	if (!waitFor( connection, "auth.fail", refusal, 15000 ))
	{
		fail( std::string( "the login probe got no auth.fail: " )
			+ ( connection.error().empty() ? "no answer" : connection.error() ) );
		return;
	}
	const std::string code = refusal.getString( "code" );
	static const char *known[] = { "files", "badlogin", "expired", "badtoken", "throttled", "maintenance",
		"unavailable" };
	for (size_t i = 0; i < sizeof( known ) / sizeof( known[ 0 ] ); ++i)
	{
		if (code == known[ i ])
		{
			ok( "a wrong password is refused with auth.fail code=" + code );
			return;
		}
	}
	fail( "the refusal carries a code the client does not know: \"" + code + "\"" );
}

/* A loose .ini of the tree, as InstallFiles sends it: the path the service knows, and the file. */
struct InstallINI
{
	std::string path;               ///< data/ini/armor.ini: lower case, '/'
	std::string full;               ///< what is opened
};

std::string lowerCase( std::string s )
{
	for (size_t i = 0; i < s.size(); ++i)
		s[i] = (char)tolower( (unsigned char)s[i] );
	return s;
}

/* Every loose .ini under dir, the tree's Data folder, kept by the engine's own rule
   (InstallFiles_checked): the .ini rules the login covers, so a translation, a model or an archive
   is never in the list, and the port's own rewrite of a rule file is left out as the game leaves it
   out. */
void collectINIs( const std::string &dir, const std::string &prefix, std::vector<InstallINI> &out )
{
	DIR *d = opendir( dir.c_str() );
	if (!d)
		return;
	std::vector<std::string> names;
	while (struct dirent *entry = readdir( d ))
	{
		const std::string name = entry->d_name;
		if (name != "." && name != "..")
			names.push_back( name );
	}
	closedir( d );
	std::sort( names.begin(), names.end() );
	for (size_t i = 0; i < names.size(); ++i)
	{
		const std::string full = dir + "/" + names[ i ];
		const std::string path = prefix + "/" + lowerCase( names[ i ] );
		struct stat info;
		if (stat( full.c_str(), &info ) != 0)
			continue;
		if (S_ISDIR( info.st_mode ))
			collectINIs( full, path, out );
		else if (InstallFiles_checked( path ))
		{
			InstallINI file;
			file.path = path;
			file.full = full;
			out.push_back( file );
		}
	}
}

/* The sha256 of the bytes the app ships: stage-overlay.sh writes each INI with CRLF, and that is what
   the game hashes and the service compares against its release. */
bool sha256OfShippedINI( const InstallINI &file, std::string &hex )
{
	FILE *f = fopen( file.full.c_str(), "rb" );
	if (!f)
		return false;
	std::string data, crlf;
	char buffer[ 65536 ];
	size_t n;
	while ((n = fread( buffer, 1, sizeof(buffer), f )) > 0)
		data.append( buffer, n );
	fclose( f );
	crlf.reserve( data.size() + data.size() / 16 );
	for (size_t i = 0; i < data.size(); ++i)
	{
		if (data[ i ] == '\n' && (i == 0 || data[ i - 1 ] != '\r'))
			crlf += '\r';
		crlf += data[ i ];
	}
	Sha256 sha;
	sha.Update( crlf.data(), crlf.size() );
	unsigned char digest[ 32 ];
	sha.Final( digest );
	char text[ 65 ];
	Sha256::Hex( digest, text );
	hex = text;
	return true;
}

/* --files: the tree's own INI list, sent as the game sends it, then a wrong password.  The service
   refuses a file its release ships whose bytes differ and names it in auth.fail, so any code but
   "files" means the list was taken and only the password was refused.  A translation is never in the
   list - InstallFiles sends the .ini rules and nothing else - so this covers the data, not the text.
   The three folders are the game's own: the overlay's INI lands in Data/INI, its Art and Window in
   Art and Window beside it (stage-overlay.sh). */
void checkInstallFiles( const char *host, unsigned short port, const char *version, const char *dataDir )
{
	std::vector<InstallINI> files;
	const std::string data = dataDir;
	collectINIs( data + "/INI", "data/ini", files );
	collectINIs( data + "/Art", "art", files );
	collectINIs( data + "/Window", "window", files );
	std::sort( files.begin(), files.end(),
		[]( const InstallINI &a, const InstallINI &b ) { return a.path < b.path; } );
	if (files.empty())
	{
		fail( std::string( "no .ini under " ) + dataDir );
		return;
	}
	std::vector<std::string> paths, hashes;
	for (size_t i = 0; i < files.size(); ++i)
	{
		std::string hex;
		if (!sha256OfShippedINI( files[ i ], hex ))
		{
			fail( "cannot read " + files[ i ].full );
			return;
		}
		paths.push_back( files[ i ].path );
		hashes.push_back( hex );
	}

	OnlineConnection connection;
	OnlineMessage welcome;
	long long ms = 0;
	std::string why;
	if (!greet( connection, host, port, OnlineConnection::FALLBACK_PORT, version, welcome, ms, why ))
	{
		fail( "the install file check could not greet: " + why );
		return;
	}
	// the game's own cut: lines under 4096 bytes, seq and last, paths and hashes at one index
	enum { BUDGET = 3900 };
	std::vector<std::string> linePaths, lineHashes;
	size_t bytes = 0;
	long long seq = 0;
	for (size_t i = 0; i <= paths.size(); ++i)
	{
		const bool end = i == paths.size();
		const size_t cost = end ? 0 : hashes[ i ].size() + 6 + paths[ i ].size();
		if ((end && seq == 0) || (!linePaths.empty() && (end || bytes + cost > BUDGET)))
		{
			OnlineMessage m;
			m.setString( "t", "files" ).setInt( "seq", seq++ ).setInt( "last", end ? 1 : 0 );
			m.setStrings( "paths", linePaths ).setStrings( "hashes", lineHashes );
			if (!connection.send( m ))
			{
				fail( std::string( "the install file list did not go out: " ) + connection.error() );
				return;
			}
			linePaths.clear();
			lineHashes.clear();
			bytes = 0;
		}
		if (!end)
		{
			linePaths.push_back( paths[ i ] );
			lineHashes.push_back( hashes[ i ] );
			bytes += cost;
		}
	}
	OnlineMessage login;
	login.setString( "t", "login" ).setString( "email", "live-check@example.invalid" )
		.setString( "pass", "not-a-password" );
	connection.send( login );
	OnlineMessage refusal;
	const bool answered = waitFor( connection, "auth.fail", refusal, 20000 );
	const std::string error = connection.error();
	connection.close();
	if (!answered)
	{
		fail( std::string( "the install file check got no auth.fail: " )
			+ ( error.empty() ? "no answer" : error ) );
		return;
	}
	const std::string code = refusal.getString( "code" );
	if (code == "files")
	{
		fail( "the service refuses " + refusal.getString( "file" )
			+ ": this tree ships bytes its release does not - put the release's copy back,"
			" or add the file to InstallFiles_own" );
		return;
	}
	ok( "the service takes all " + std::to_string( files.size() )
		+ " install files this tree sends (refused with code=" + code + ", not a file)" );
}

}

int main( int argc, char **argv )
{
	bool wantFallback = false, wantLogin = false;
	const char *filesDir = NULL;
	const char *positional[ 3 ] = { NULL, NULL, NULL };
	int found = 0;
	for (int i = 1; i < argc; ++i)
	{
		if (strcmp( argv[ i ], "--fallback" ) == 0)
			wantFallback = true;
		else if (strcmp( argv[ i ], "--login" ) == 0)
			wantLogin = true;
		else if (strcmp( argv[ i ], "--files" ) == 0 && i + 1 < argc)
			filesDir = argv[ ++i ];
		else if (found < 3)
			positional[ found++ ] = argv[ i ];
		else
			found = 4;
	}
	if (found != 3)
	{
		fprintf( stderr,
			"usage: %s <host> <port> <version> [--fallback] [--login] [--files <Data folder>]\n",
			argv[ 0 ] );
		return 2;
	}
	const char *host = positional[ 0 ];
	const unsigned short port = (unsigned short)atoi( positional[ 1 ] );
	const char *version = positional[ 2 ];
	if (port == 0)
	{
		fprintf( stderr, "%s: \"%s\" is not a port\n", argv[ 0 ], positional[ 1 ] );
		return 2;
	}

	printf( "host %s port %d version %s\n", host, (int)port, version );

	OnlineConnection connection;
	OnlineMessage welcome;
	long long ms = 0;
	std::string why;
	if (greet( connection, host, port, OnlineConnection::FALLBACK_PORT, version, welcome, ms, why ))
	{
		const long long relayPort = welcome.getInt( "relayPort" );
		std::string summary = "welcome in " + std::to_string( ms ) + " ms";
		OnlineMessage server;
		if (welcome.getObject( "server", server ) && !server.getString( "name" ).empty())
			summary += ", server \"" + server.getString( "name" ) + "\"";
		OnlineMessage counts;
		if (welcome.getObject( "counts", counts ))
			summary += ", " + std::to_string( counts.getInt( "players" ) ) + " players, "
				+ std::to_string( counts.getInt( "games" ) ) + " games";
		ok( summary );
		if (relayPort >= 1 && relayPort <= 65535)
			ok( "the welcome names the match relay: " + std::to_string( relayPort ) );
		else
			fail( "the welcome names no usable relayPort (" + std::to_string( relayPort ) + ")" );
		if (welcome.getString( "config" ).find( "<QMMaps>" ) != std::string::npos)
			ok( "the welcome carries the Quick Match map list" );
		else
			note( "the welcome carries no <QMMaps> section" );
		if (welcome.has( "names" ) || welcome.has( "xp" ) || welcome.has( "friends" ))
			ok( "the welcome echoes the features the hello asked for" );
		else
			note( "the welcome echoes none of names/xp/friends" );

		const long long pingStarted = nowMS();
		OnlineMessage ping, pong;
		ping.setString( "t", "ping" ).setInt( "n", 1 );
		if (!connection.send( ping ))
			fail( std::string( "ping: " ) + connection.error() );
		else if (!waitFor( connection, "pong", pong, 10000 ))
			fail( "no pong in 10 s" );
		else if (pong.getInt( "n", -1 ) != 1)
			fail( "the pong does not carry our number back" );
		else
			ok( "ping -> pong in " + std::to_string( nowMS() - pingStarted ) + " ms" );

		if (wantLogin)
			checkLogin( connection );
	}
	else
	{
		fail( why );
	}
	if (connection.droppedLines() != 0)
		fail( std::to_string( connection.droppedLines() ) + " line(s) the reader refused" );
	connection.close();

	checkFallback( host, port, version, false );
	if (wantFallback)
		checkFallback( host, OnlineConnection::FALLBACK_PORT, version, true );
	if (filesDir)
		checkInstallFiles( host, port, version, filesDir );

	if (failures != 0)
	{
		printf( "%d check(s) failed\n", failures );
		return 1;
	}
	printf( "OK the service answers this build's own client\n" );
	return 0;
}
