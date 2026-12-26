# Run from a new checkout. Does not sign, install or touch connected devices.
$ErrorActionPreference = 'Stop'
Push-Location -LiteralPath $PSScriptRoot
try {
    node performance-qa/frames.test.cjs
    if ($LASTEXITCODE -ne 0) { throw "Frame parser test failed" }
    node performance-qa/verify.cjs performance-qa/desktop
    if ($LASTEXITCODE -ne 0) { throw "Reference OCR scores failed" }
    & .\gradlew.bat :kit:testDebugUnitTest :core:source:test :core:ocr:testDebugUnitTest :app:testDebugUnitTest
    if ($LASTEXITCODE -ne 0) { throw "Gradle tests failed" }
    & .\gradlew.bat :app:assembleDebug :app:assembleRelease
    if ($LASTEXITCODE -ne 0) { throw "Gradle build failed" }
    Get-ChildItem -Path app/build/outputs/apk -Filter *.apk -Recurse | Get-FileHash -Algorithm SHA256
} finally {
    Pop-Location
}
