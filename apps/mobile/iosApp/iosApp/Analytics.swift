import FirebaseAnalytics
import FirebaseCore
import FirebaseCrashlytics
import Foundation
import Shared

/// Usage statistics and crash reports, as on Android: one switch for both, nothing about the person's content, no
/// advertising identifier, and nothing sent in the EEA, UK and Switzerland until they allow it. Firebase stays off
/// until `GoogleService-Info.plist` is added next to this file, and in debug builds.
final class AppAnalytics: NSObject, IosAnalytics {
    static let shared = AppAnalytics()
    private let key = "share_usage_stats"
    private var available = false

    func start() {
        #if !DEBUG
        guard Bundle.main.path(forResource: "GoogleService-Info", ofType: "plist") != nil else { return }
        FirebaseApp.configure()
        available = true
        apply(collecting)
        #endif
    }

    var collecting: Bool { UserDefaults.standard.object(forKey: key) as? Bool ?? !consentRegion }
    var choicePending: Bool { available && consentRegion && UserDefaults.standard.object(forKey: key) == nil }

    func setEnabled(enabled: Bool) {
        UserDefaults.standard.set(enabled, forKey: key)
        apply(enabled)
    }

    /// `value` is a short identifier, never user text.
    func event(name: String, key: String, value: String) {
        guard available, collecting else { return }
        Analytics.logEvent(name, parameters: key.isEmpty ? nil : [key: value])
    }

    func screen(name: String) {
        guard available, collecting else { return }
        Crashlytics.crashlytics().setCustomValue(name, forKey: "screen")
        Analytics.logEvent(AnalyticsEventScreenView, parameters: [AnalyticsParameterScreenName: name])
    }

    private func apply(_ enabled: Bool) {
        guard available else { return }
        Analytics.setConsent([.analyticsStorage: enabled ? .granted : .denied, .adStorage: .denied,
                              .adUserData: .denied, .adPersonalization: .denied])
        Analytics.setAnalyticsCollectionEnabled(enabled)
        Crashlytics.crashlytics().setCrashlyticsCollectionEnabled(enabled)
    }

    private var consentRegion: Bool {
        let countries: Set = ["AT", "BE", "BG", "HR", "CY", "CZ", "DK", "EE", "FI", "FR", "DE", "GR", "HU", "IE", "IT", "LV", "LT", "LU",
                              "MT", "NL", "PL", "PT", "RO", "SK", "SI", "ES", "SE", "IS", "LI", "NO", "GB", "CH"]
        return countries.contains(Locale.current.region?.identifier ?? "") || TimeZone.current.identifier.hasPrefix("Europe/")
    }
}
