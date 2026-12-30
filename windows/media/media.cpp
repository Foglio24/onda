// seaglass-media.exe: the song in Windows's own media panel (the volume flyout, the lock screen, the taskbar), with its
// cover and its buttons, for Seaglass, which starts it with the first song and closes it when it quits. Windows gives the
// panel to a window, and Java's can't ask for it: this one has a window nobody sees. Built by
// .github/workflows/windows.yml; app/src/main/kotlin/com/onda/seaglass/MediaPanel.kt talks to it, in UTF-8:
//
//   in   song <tab> title <tab> artist <tab> album <tab> cover    (the cover: an https address, or nothing)
//        playing 61000 215000 | paused 61000 215000               (where it is and how long it lasts, in milliseconds)
//        none                                                     (nothing to show; it ends with its input)
//   out  ready                                                    (Windows gave it the panel)
//        play | pause | stop | next | previous | seek 61000       (what the user pressed)

#include <windows.h>

#include <shobjidl.h>
#include <systemmediatransportcontrolsinterop.h>

#include <algorithm>
#include <atomic>
#include <charconv>
#include <chrono>
#include <cstdio>
#include <iostream>
#include <memory>
#include <mutex>
#include <optional>
#include <string>
#include <string_view>
#include <thread>
#include <vector>

#include <winrt/Windows.Foundation.Collections.h>
#include <winrt/Windows.Foundation.h>
#include <winrt/Windows.Media.Control.h>
#include <winrt/Windows.Media.h>
#include <winrt/Windows.Storage.Streams.h>

using namespace winrt;
using namespace winrt::Windows::Foundation;
using namespace winrt::Windows::Media;
using namespace winrt::Windows::Storage::Streams;

namespace {

/// The name Windows knows it by: the installer registers "Seaglass" and its icon for it.
constexpr wchar_t app_id[] = L"Seaglass.MediaPanel";
constexpr UINT told = WM_APP + 1;

std::mutex output;

void say(std::string const& line) {
    std::lock_guard lock(output);
    std::cout << line << '\n' << std::flush;
}

std::vector<std::string> split(std::string_view line, char by) {
    std::vector<std::string> parts;
    for (;;) {
        auto const end = line.find(by);
        parts.emplace_back(line.substr(0, end));
        if (end == std::string_view::npos) return parts;
        line.remove_prefix(end + 1);
    }
}

std::optional<int64_t> number(std::string_view text) {
    int64_t value = 0;
    auto const [end, error] = std::from_chars(text.data(), text.data() + text.size(), value);
    if (error != std::errc() || end != text.data() + text.size() || value < 0) return std::nullopt;
    return value;
}

class Panel {
public:
    explicit Panel(HWND window) {
        auto const interop = get_activation_factory<SystemMediaTransportControls, ISystemMediaTransportControlsInterop>();
        check_hresult(interop->GetForWindow(window, guid_of<SystemMediaTransportControls>(), put_abi(controls)));
        controls.IsEnabled(false);
        controls.IsPlayEnabled(true);
        controls.IsPauseEnabled(true);
        controls.IsStopEnabled(true);
        controls.IsNextEnabled(true);
        controls.IsPreviousEnabled(true);
        controls.ButtonPressed([](auto&&, SystemMediaTransportControlsButtonPressedEventArgs const& pressed) {
            switch (pressed.Button()) {
                case SystemMediaTransportControlsButton::Play: say("play"); break;
                case SystemMediaTransportControlsButton::Pause: say("pause"); break;
                case SystemMediaTransportControlsButton::Stop: say("stop"); break;
                case SystemMediaTransportControlsButton::Next: say("next"); break;
                case SystemMediaTransportControlsButton::Previous: say("previous"); break;
                default: break;
            }
        });
        controls.PlaybackPositionChangeRequested([](auto&&, PlaybackPositionChangeRequestedEventArgs const& asked) {
            auto const time = std::chrono::duration_cast<std::chrono::milliseconds>(asked.RequestedPlaybackPosition()).count();
            say("seek " + std::to_string(std::max<int64_t>(0, time)));
        });
    }

    /// A line of the app's. What can't be read is left out.
    void hear(std::string const& line) {
        if (line.starts_with("song\t")) {
            auto const parts = split(line, '\t');
            if (parts.size() == 5) song(parts[1], parts[2], parts[3], parts[4]);
        } else if (line == "none") {
            controls.DisplayUpdater().ClearAll();
            controls.DisplayUpdater().Update();
            controls.IsEnabled(false);
        } else if (auto const parts = split(line, ' '); parts.size() == 3 && (parts[0] == "playing" || parts[0] == "paused")) {
            auto const position = number(parts[1]);
            auto const length = number(parts[2]);
            if (position && length) at(parts[0] == "playing", *position, *length);
        }
    }

    hstring title() const { return controls.DisplayUpdater().MusicProperties().Title(); }
    bool playing() const { return controls.PlaybackStatus() == MediaPlaybackStatus::Playing; }

private:
    void song(std::string const& title, std::string const& artist, std::string const& album, std::string const& cover) {
        controls.IsEnabled(true);
        auto const display = controls.DisplayUpdater();
        display.ClearAll();
        display.Type(MediaPlaybackType::Music);
        display.MusicProperties().Title(to_hstring(title));
        display.MusicProperties().Artist(to_hstring(artist));
        display.MusicProperties().AlbumTitle(to_hstring(album));
        if (cover.starts_with("https://")) {
            try {
                display.Thumbnail(RandomAccessStreamReference::CreateFromUri(Uri(to_hstring(cover))));
            } catch (hresult_error const&) {
                // Without a cover, then.
            }
        }
        display.Update();
    }

    void at(bool playing, int64_t position, int64_t length) {
        controls.PlaybackStatus(playing ? MediaPlaybackStatus::Playing : MediaPlaybackStatus::Paused);
        SystemMediaTransportControlsTimelineProperties timeline;
        std::chrono::milliseconds const end(length);
        timeline.StartTime(TimeSpan::zero());
        timeline.MinSeekTime(TimeSpan::zero());
        timeline.EndTime(end);
        timeline.MaxSeekTime(end);
        timeline.Position(std::chrono::milliseconds(std::min(position, length)));
        controls.UpdateTimelineProperties(timeline);
    }

    SystemMediaTransportControls controls{nullptr};
};

LRESULT CALLBACK procedure(HWND window, UINT message, WPARAM w, LPARAM l) {
    if (message == told) {
        std::unique_ptr<std::string> const line(reinterpret_cast<std::string*>(l));
        if (auto* const panel = reinterpret_cast<Panel*>(GetWindowLongPtrW(window, GWLP_USERDATA))) {
            try {
                panel->hear(*line);
            } catch (hresult_error const&) {
                // The panel is Windows's: a refusal costs that line, not the program.
            }
        }
        return 0;
    }
    if (message == WM_DESTROY) {
        PostQuitMessage(0);
        return 0;
    }
    return DefWindowProcW(window, message, w, l);
}

/// A window of its own that is never shown (a message-only one isn't given the panel).
HWND hidden_window() {
    WNDCLASSW type{};
    type.lpfnWndProc = procedure;
    type.hInstance = GetModuleHandleW(nullptr);
    type.lpszClassName = app_id;
    check_bool(RegisterClassW(&type) != 0);
    HWND const window = CreateWindowExW(WS_EX_TOOLWINDOW, app_id, L"Seaglass", WS_POPUP, 0, 0, 0, 0, nullptr, nullptr, type.hInstance, nullptr);
    check_bool(window != nullptr);
    return window;
}

/// The messages of the next moments, as in the program's own loop.
void pump(DWORD milliseconds) {
    auto const end = GetTickCount64() + milliseconds;
    while (GetTickCount64() < end) {
        MSG message;
        while (PeekMessageW(&message, nullptr, 0, 0, PM_REMOVE)) DispatchMessageW(&message);
        Sleep(10);
    }
}

/// For CI: a song is shown, and Windows itself is asked what it shows.
int self_test() {
    int failures = 0;
    auto check = [&](bool good, char const* what) {
        say(std::string(good ? "ok   " : "FAIL ") + what);
        if (!good) failures++;
    };
    check(number("61000") == 61000 && !number("-1") && !number("6x") && !number(""), "a time is read, and what isn't one is not");
    check(split("a\t\tb", '\t') == std::vector<std::string>{"a", "", "b"}, "an empty field stays in its place");
    Panel panel(hidden_window());
    panel.hear("song\tPerch\xC3\xA9 no\tAda\tUno\t");
    panel.hear("playing 1000 215000");
    check(panel.title() == L"Perch\u00E9 no" && panel.playing(), "the panel has the song");
    panel.hear("song\tonly a title");
    panel.hear("playing 1 x");
    panel.hear("song\tDue\tAda\tUno\tnot an address");
    check(panel.title() == L"Due", "a line that can't be read changes nothing, a cover that can't is left out");
    panel.hear("paused 2000 215000");
    pump(1500);
    // What the volume flyout reads. (Asked on another thread: this one has a window's messages to look after.)
    bool seen = false;
    std::string problem;
    std::atomic<bool> asked = false;
    std::thread asking([&] {
        init_apartment();
        try {
            using namespace winrt::Windows::Media::Control;
            auto const manager = GlobalSystemMediaTransportControlsSessionManager::RequestAsync().get();
            for (auto const& session : manager.GetSessions()) {
                auto const shown = session.TryGetMediaPropertiesAsync().get();
                say("     " + to_string(session.SourceAppUserModelId()) + ": " + to_string(shown.Title()) + " - " + to_string(shown.Artist()));
                if (shown.Title() == L"Due" && shown.Artist() == L"Ada") seen = true;
            }
        } catch (hresult_error const& error) {
            problem = to_string(error.message());
        }
        asked = true;
    });
    while (!asked) pump(50);
    asking.join();
    if (!problem.empty()) say("     Windows doesn't say what it shows: " + problem);
    check(seen, "Windows shows the song");
    panel.hear("none");
    return failures == 0 ? 0 : 1;
}

}  // namespace

int main(int argc, char** argv) {
    init_apartment(apartment_type::single_threaded);
    SetCurrentProcessExplicitAppUserModelID(app_id);
    try {
        if (argc > 1 && std::string_view(argv[1]) == "--self-test") return self_test();
        HWND const window = hidden_window();
        Panel panel(window);
        SetWindowLongPtrW(window, GWLP_USERDATA, reinterpret_cast<LONG_PTR>(&panel));
        say("ready");
        std::thread([window] {
            for (std::string line; std::getline(std::cin, line);) {
                if (!line.empty() && line.back() == '\r') line.pop_back();
                auto text = std::make_unique<std::string>(std::move(line));
                if (PostMessageW(window, told, 0, reinterpret_cast<LPARAM>(text.get()))) text.release();
            }
            // Its input is over: the panel is given back, then the program ends.
            auto last = std::make_unique<std::string>("none");
            if (PostMessageW(window, told, 0, reinterpret_cast<LPARAM>(last.get()))) last.release();
            PostMessageW(window, WM_CLOSE, 0, 0);
        }).detach();
        MSG message;
        while (GetMessageW(&message, nullptr, 0, 0) > 0) DispatchMessageW(&message);
    } catch (hresult_error const& error) {
        char text[32];
        std::snprintf(text, sizeof text, "error %08X", static_cast<unsigned>(error.code().value));
        say(text);
        return 1;
    }
    return 0;
}
