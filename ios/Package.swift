// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "FinMoneyiOS",
    platforms: [
        .iOS(.v16),
        .macOS(.v13)
    ],
    products: [
        .library(
            name: "FinMoneyShared",
            targets: ["FinMoneyShared"]
        ),
        .library(
            name: "FinMoneyApp",
            targets: ["FinMoneyApp"]
        )
    ],
    dependencies: [
        // When opening on macOS/Xcode, uncomment to link Firebase Auth & Firestore:
        // .package(url: "https://github.com/firebase/firebase-ios-sdk.git", from: "11.0.0"),
        // .package(url: "https://github.com/google/GoogleSignIn-iOS.git", from: "8.0.0")
    ],
    targets: [
        .target(
            name: "FinMoneyShared",
            dependencies: [],
            path: "Sources/FinMoneyShared",
            resources: [
                .process("Resources")
            ]
        ),
        .target(
            name: "FinMoneyApp",
            dependencies: ["FinMoneyShared"],
            path: "Sources/FinMoneyApp"
        ),
        .testTarget(
            name: "FinMoneySharedTests",
            dependencies: ["FinMoneyShared"],
            path: "Tests/FinMoneySharedTests"
        )
    ]
)
