# SPDX-License-Identifier: GPL-3.0-or-later
# Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

<#
.SYNOPSIS
Compares NTRIP sourcetable responses without changing the Android app.
.EXAMPLE
powershell -NoProfile -File .\scripts\diagnose-ntrip.ps1 -Caster rtk2go.com
.EXAMPLE
powershell -NoProfile -File .\scripts\diagnose-ntrip.ps1 -SelfTest
#>
[CmdletBinding()]
param(
    [string]$Caster,
    [ValidateRange(1, 65535)][int]$Port = 2101,
    [switch]$Tls,
    [switch]$Anonymous,
    [ValidateRange(1, 120)][int]$TimeoutSeconds = 15,
    [string]$ReportPath,
    [switch]$SelfTest
)

$ErrorActionPreference = 'Stop'

# A byte-oriented reader avoids HTTP libraries normalizing legacy NTRIP responses.
if (-not ('HereishDiagnostics.Probe' -as [type])) {
    Add-Type -TypeDefinition @'
using System;
using System.IO;
using System.Net.Sockets;
using System.Net.Security;
using System.Text;
using System.Text.RegularExpressions;
using System.Diagnostics;
using System.Threading.Tasks;

namespace HereishDiagnostics {
    public sealed class Result {
        public string RequestVariant;
        public string Outcome;
        public string Stage;
        public long ElapsedMs;
        public string Protocol;
        public int StatusCode;
        public string ContentType = "missing";
        public string TransferEncoding = "identity";
        public long ContentLength = -1;
        public int BodyBytes;
        public string BodyKind = "not observed";
        public int MountpointRecords;
        public bool EndSourcetable;
        public bool Complete;
        public bool Rtcm3CrcValid;
        public string RejectionHint = "none";
    }

    public static class Probe {
        const int Limit = 4 * 1024 * 1024;
        static readonly Encoding Latin = Encoding.GetEncoding(28591);

        static void SetTimeout(Stream stream, Stopwatch clock, int timeoutMs) {
            long remaining = timeoutMs - clock.ElapsedMilliseconds;
            if (remaining <= 0) throw new TimeoutException();
            stream.ReadTimeout = (int)remaining;
            stream.WriteTimeout = (int)remaining;
        }

        static string ReadLine(Stream stream, Stopwatch clock, int timeoutMs) {
            using (var line = new MemoryStream()) {
                for (;;) {
                    SetTimeout(stream, clock, timeoutMs);
                    int b = stream.ReadByte();
                    if (b < 0) throw new EndOfStreamException();
                    if (b == 10) return Latin.GetString(line.ToArray()).TrimEnd('\r');
                    line.WriteByte((byte)b);
                    if (line.Length > 16384) throw new InvalidDataException();
                }
            }
        }

        // Only fixed classifications and numeric metadata leave the probe.
        // Never return arbitrary status text, headers, body text or exception messages.
        public static Result Run(string host, int port, bool tls, string authorization,
                                 int variant, int timeoutMs) {
            var result = new Result();
            result.RequestVariant = variant == 0 ? "App NTRIP 2" :
                variant == 1 ? "App NTRIP 1 fallback" : "Minimal legacy NTRIP 1";
            var clock = Stopwatch.StartNew();
            byte[] body = new byte[0];
            bool chunked = false;
            try {
                result.Stage = "TCP/DNS";
                using (var client = new TcpClient()) {
                    var pending = client.BeginConnect(host, port, null, null);
                    using (pending.AsyncWaitHandle) {
                        if (!pending.AsyncWaitHandle.WaitOne(timeoutMs)) throw new TimeoutException();
                        client.EndConnect(pending);
                    }
                    using (Stream network = client.GetStream()) {
                        Stream stream = network;
                        if (tls) {
                            result.Stage = "TLS";
                            var ssl = new SslStream(network, false);
                            stream = ssl;
                            SetTimeout(stream, clock, timeoutMs);
                            // System certificate and hostname validation remain enabled.
                            ssl.AuthenticateAsClient(host);
                        }
                        try {
                            result.Stage = "request";
                            string request = variant == 0 ? "GET / HTTP/1.1\r\n" :
                                "GET / HTTP/1.0\r\n";
                            if (variant < 2) request += "Host: " + host + "\r\n";
                            if (variant == 0) request += "Ntrip-Version: Ntrip/2.0\r\n";
                            request += "User-Agent: NTRIP here-ish/0.1\r\n";
                            if (variant < 2) request += "Connection: close\r\n";
                            if (!String.IsNullOrEmpty(authorization))
                                request += "Authorization: Basic " + authorization + "\r\n";
                            byte[] bytes = Latin.GetBytes(request + "\r\n");
                            SetTimeout(stream, clock, timeoutMs);
                            stream.Write(bytes, 0, bytes.Length);
                            stream.Flush();
                            result.Stage = "status";
                            string status = ReadLine(stream, clock, timeoutMs);
                            Match match = Regex.Match(status,
                                @"^(HTTP/1\.[01]|SOURCETABLE|ICY) ([0-9]{3})(?: |$)");
                            if (!match.Success) throw new InvalidDataException();
                            result.Protocol = match.Groups[1].Value;
                            result.StatusCode = Int32.Parse(match.Groups[2].Value);
                            result.Stage = "headers";
                            // ICY v1 streams have no HTTP headers. Legacy sourcetables
                            // may also put their first record immediately after status.
                            if (result.Protocol != "ICY") {
                                for (int i = 0; ; i++) {
                                    if (i >= 100) throw new InvalidDataException();
                                    string line = ReadLine(stream, clock, timeoutMs);
                                    if (line.Length == 0) break;
                                    if (result.Protocol == "SOURCETABLE" &&
                                            Regex.IsMatch(line, @"^(STR;|CAS;|NET;|ENDSOURCETABLE)")) {
                                        body = Latin.GetBytes(line + "\r\n");
                                        break;
                                    }
                                    int colon = line.IndexOf(':');
                                    if (colon < 1) throw new InvalidDataException();
                                    string name = line.Substring(0, colon).ToLowerInvariant();
                                    string value = line.Substring(colon + 1).Trim().ToLowerInvariant();
                                    if (name == "content-type") {
                                        string type = value.Split(';')[0].Trim();
                                        result.ContentType = type == "gnss/data" ||
                                            type == "gnss/sourcetable" || type == "text/html" ||
                                            type == "text/plain" ? type : "other";
                                    }
                                    if (name == "transfer-encoding") {
                                        chunked = value == "chunked";
                                        result.TransferEncoding = chunked ? "chunked" : "unsupported";
                                    }
                                    if (name == "content-length") {
                                        long length;
                                        if (!Int64.TryParse(value, out length) || length < 0)
                                            throw new InvalidDataException();
                                        result.ContentLength = length;
                                    }
                                }
                            }
                            result.Stage = "body";
                            using (var capture = new MemoryStream()) {
                                capture.Write(body, 0, body.Length);
                                byte[] buffer = new byte[8192];
                                for (;;) {
                                    bool framed;
                                    body = Decode(capture.ToArray(), chunked, out framed);
                                    Inspect(result, body);
                                    result.Complete = result.EndSourcetable || framed ||
                                        (!chunked && result.ContentLength >= 0 &&
                                         capture.Length >= result.ContentLength);
                                    if (result.EndSourcetable || result.Complete) {
                                        result.Outcome = result.EndSourcetable ?
                                            "complete sourcetable" : "response received";
                                        break;
                                    }
                                    if (capture.Length >= Limit) {
                                        result.Outcome = "capture limit reached";
                                        break;
                                    }
                                    SetTimeout(stream, clock, timeoutMs);
                                    int count = stream.Read(buffer, 0,
                                        Math.Min(buffer.Length, Limit - (int)capture.Length));
                                    if (count == 0) {
                                        result.Complete = !chunked && (result.ContentLength < 0 ||
                                            capture.Length >= result.ContentLength);
                                        result.Outcome = chunked ? "truncated chunked body" :
                                            result.Complete ? "connection closed" :
                                            "truncated Content-Length body";
                                        break;
                                    }
                                    capture.Write(buffer, 0, count);
                                }
                            }
                        } finally {
                            if (stream != network) stream.Dispose();
                        }
                    }
                }
            } catch (TimeoutException) {
                result.Outcome = "deadline exceeded";
            } catch (System.Security.Authentication.AuthenticationException) {
                result.Outcome = "TLS authentication failed";
            } catch (SocketException e) {
                result.Outcome = "socket failure: " + e.SocketErrorCode;
            } catch (InvalidDataException) {
                result.Outcome = "malformed or unsupported response";
            } catch (IOException e) {
                var socket = e.InnerException as SocketException;
                result.Outcome = socket != null && socket.SocketErrorCode == SocketError.TimedOut ?
                    "read/write timeout" : "I/O failure";
            } finally {
                Inspect(result, body);
                result.ElapsedMs = clock.ElapsedMilliseconds;
            }
            return result;
        }

        static byte[] Decode(byte[] raw, bool chunked, out bool complete) {
            complete = false;
            if (!chunked) return raw;
            using (var decoded = new MemoryStream()) {
                int offset = 0;
                while (offset < raw.Length) {
                    int end = offset;
                    while (end + 1 < raw.Length && !(raw[end] == 13 && raw[end + 1] == 10)) end++;
                    if (end + 1 >= raw.Length) break;
                    string line = Latin.GetString(raw, offset, end - offset).Split(';')[0];
                    int length;
                    if (!Int32.TryParse(line, System.Globalization.NumberStyles.HexNumber,
                            System.Globalization.CultureInfo.InvariantCulture, out length) ||
                            length < 0) throw new InvalidDataException();
                    offset = end + 2;
                    if (length == 0) { complete = true; break; }
                    int available = Math.Min(length, raw.Length - offset);
                    decoded.Write(raw, offset, available);
                    if (available < length || raw.Length - offset - length < 2) break;
                    offset += length;
                    if (raw[offset] != 13 || raw[offset + 1] != 10)
                        throw new InvalidDataException();
                    offset += 2;
                }
                return decoded.ToArray();
            }
        }

        static void Inspect(Result result, byte[] body) {
            result.BodyBytes = body.Length;
            string text = Latin.GetString(body);
            result.MountpointRecords = Regex.Matches(text, @"(?m)^STR;").Count;
            result.EndSourcetable = Regex.IsMatch(text, @"(?m)^ENDSOURCETABLE\r?$");
            if (result.MountpointRecords > 0 || result.EndSourcetable)
                result.BodyKind = "sourcetable";
            else if (Regex.IsMatch(text, @"(?is)^\s*(<!doctype html|<html|<head|<body)"))
                result.BodyKind = "HTML";
            else if (body.Length > 0) result.BodyKind = "unrecognized";
            string lower = text.ToLowerInvariant();
            if (lower.Contains("email") || lower.Contains("e-mail"))
                result.RejectionHint = "response mentions email";
            if (lower.Contains("banned") || lower.Contains("blocked"))
                result.RejectionHint = "response mentions blocked/banned";
            // A D3 byte alone is insufficient evidence of RTCM: validate CRC24Q.
            for (int i = 0; i + 6 <= body.Length; i++) {
                if (body[i] != 0xD3 || (body[i + 1] & 0xFC) != 0) continue;
                int length = ((body[i + 1] & 3) << 8) | body[i + 2];
                int end = i + 3 + length;
                if (end + 3 > body.Length) continue;
                uint crc = 0;
                for (int j = i; j < end; j++) {
                    crc ^= (uint)body[j] << 16;
                    for (int k = 0; k < 8; k++) {
                        crc <<= 1;
                        if ((crc & 0x1000000) != 0) crc ^= 0x1864CFB;
                    }
                }
                uint expected = ((uint)body[end] << 16) |
                    ((uint)body[end + 1] << 8) | body[end + 2];
                if ((crc & 0xFFFFFF) == expected) {
                    result.Rtcm3CrcValid = true;
                    result.BodyKind = "RTCM 3 (CRC validated)";
                    break;
                }
            }
        }

        public static void SelfTest() {
            string table = "STR;TEST\r\nENDSOURCETABLE\r\n";
            var result = new Result();
            Inspect(result, Latin.GetBytes(table));
            if (!result.EndSourcetable || result.MountpointRecords != 1)
                throw new Exception("Sourcetable classification failed");
            bool complete;
            byte[] decoded = Decode(Latin.GetBytes("4\r\nSTR;\r\n3\r\nTES\r\n0\r\n\r\n"),
                true, out complete);
            if (!complete || Latin.GetString(decoded) != "STR;TES")
                throw new Exception("Chunk decoding failed");
            result = new Result();
            Inspect(result, Latin.GetBytes("<html>requires eMail secret</html>"));
            if (result.BodyKind != "HTML" || result.RejectionHint != "response mentions email")
                throw new Exception("HTML classification failed");
            byte[] partial = Decode(Latin.GetBytes("5\r\nENDS\r\n"), true, out complete);
            if (complete || Latin.GetString(partial) != "ENDS\r")
                throw new Exception("Partial chunk handling failed");
            result = new Result();
            Inspect(result, new byte[] { 0xD3, 0, 0, 0x47, 0xEA, 0x4B });
            if (!result.Rtcm3CrcValid) throw new Exception("RTCM CRC classification failed");
            // Exercise the real network reader, including a valid table with wrong MIME.
            string[] replies = {
                "HTTP/1.1 200 OK\r\nContent-Type: gnss/data\r\n\r\n" + table,
                "SOURCETABLE 200 OK\r\n" + table,
                "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n" +
                    table.Length.ToString("X") + "\r\n" + table + "\r\n0\r\n\r\n",
                "HTTP/1.1 400 secret\r\nContent-Type: text/html\r\nContent-Length: 0\r\n\r\n",
                "HTTP/1.1 200 OK\r\nContent-Length: 100\r\n\r\nshort"
            };
            foreach (string reply in replies) {
                var listener = new TcpListener(System.Net.IPAddress.Loopback, 0);
                listener.Start();
                try {
                    int port = ((System.Net.IPEndPoint)listener.LocalEndpoint).Port;
                    Task peer = Task.Run(() => {
                        using (TcpClient client = listener.AcceptTcpClient())
                        using (Stream stream = client.GetStream()) {
                            var clock = Stopwatch.StartNew();
                            while (ReadLine(stream, clock, 2000).Length > 0) { }
                            byte[] bytes = Latin.GetBytes(reply);
                            stream.Write(bytes, 0, bytes.Length);
                            stream.Flush();
                        }
                    });
                    Result got = Run("127.0.0.1", port, false, "", 0, 2000);
                    if (reply.Contains(table) && (!got.EndSourcetable || !got.Complete))
                        throw new Exception("Network sourcetable test failed: " + got.Outcome);
                    if (reply.Contains("400 secret") && got.StatusCode != 400)
                        throw new Exception("Status classification failed");
                    if (reply.EndsWith("short") &&
                            (got.Complete || got.Outcome != "truncated Content-Length body"))
                        throw new Exception("Truncated length test failed");
                    if (!peer.Wait(3000)) throw new Exception("Test peer did not stop");
                } finally { listener.Stop(); }
            }
            var silent = new TcpListener(System.Net.IPAddress.Loopback, 0);
            silent.Start();
            try {
                int port = ((System.Net.IPEndPoint)silent.LocalEndpoint).Port;
                Task peer = Task.Run(() => {
                    using (TcpClient client = silent.AcceptTcpClient())
                    using (Stream stream = client.GetStream()) {
                        var clock = Stopwatch.StartNew();
                        while (ReadLine(stream, clock, 2000).Length > 0) { }
                        byte[] bytes = Latin.GetBytes("HTTP/1.1 200 OK\r\n" +
                            "Content-Type: gnss/data\r\n\r\nSTR;TEST\r\n");
                        stream.Write(bytes, 0, bytes.Length);
                        stream.Flush();
                        System.Threading.Thread.Sleep(1200);
                    }
                });
                Result got = Run("127.0.0.1", port, false, "", 2, 600);
                if (got.Stage != "body" || got.MountpointRecords != 1 || got.Complete ||
                        got.EndSourcetable || got.ElapsedMs > 3000)
                    throw new Exception("Silent body timeout test failed");
                if (!peer.Wait(3000)) throw new Exception("Timeout test peer did not stop");
            } finally { silent.Stop(); }
        }
    }
}
'@
}

if ($SelfTest) {
    [HereishDiagnostics.Probe]::SelfTest()
    Write-Output 'Diagnostic self-tests passed (local TCP only).'
    return
}

if ([string]::IsNullOrWhiteSpace($Caster) -or $Caster -match '[\s/\\:]') {
    throw 'Specify a hostname with -Caster (no URL prefix or port).'
}

Write-Host "Target: ${Caster}:$Port; TLS: $($Tls.IsPresent)"
Write-Host 'Three sequential root requests; no mountpoint subscription and no Android changes.'
Write-Host 'The report contains classifications only, not credentials or raw response text.'
if (-not $Tls) {
    Write-Warning 'Without -Tls, NTRIP Basic credentials travel unencrypted to the caster.'
}
$authorization = ''
$password = $null
$pointer = [IntPtr]::Zero
try {
    if (-not $Anonymous) {
        $username = Read-Host 'Caster username (email for RTK2go)'
        if ([string]::IsNullOrWhiteSpace($username) -or $username.Contains(':')) {
            throw 'A nonempty username without a colon is required; use -Anonymous if intended.'
        }
        $password = Read-Host 'Caster password (press Enter if empty)' -AsSecureString
        $pointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($password)
        $plain = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer)
        $authorization = [Convert]::ToBase64String(
            [Text.Encoding]::UTF8.GetBytes($username + ':' + $plain))
        $plain = $null
    }
    $results = @()
    for ($variant = 0; $variant -lt 3; $variant++) {
        if ($variant -gt 0) { Start-Sleep -Seconds 2 }
        Write-Host "`nSending request $($variant + 1) of 3..."
        $result = [HereishDiagnostics.Probe]::Run($Caster, $Port, $Tls.IsPresent,
            $authorization, $variant, $TimeoutSeconds * 1000)
        $results += $result
        $result | Format-List | Out-Host
    }
    $report = [ordered]@{
        CapturedUtc = [DateTime]::UtcNow.ToString('o')
        Caster = $Caster
        Port = $Port
        Tls = $Tls.IsPresent
        AuthenticationSent = -not [string]::IsNullOrEmpty($authorization)
        Results = $results
    }
    if ($ReportPath) {
        # Refuse to overwrite an existing report or source file.
        $json = $report | ConvertTo-Json -Depth 5
        $file = [IO.File]::Open($ExecutionContext.SessionState.Path.
            GetUnresolvedProviderPathFromPSPath($ReportPath), [IO.FileMode]::CreateNew)
        try {
            $bytes = [Text.Encoding]::UTF8.GetBytes($json)
            $file.Write($bytes, 0, $bytes.Length)
        } finally { $file.Dispose() }
        Write-Host "Sanitized report saved to $ReportPath"
    }
} finally {
    if ($pointer -ne [IntPtr]::Zero) {
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer)
    }
    if ($password) { $password.Dispose() }
    $authorization = $null
    $username = $null
    $plain = $null
}
