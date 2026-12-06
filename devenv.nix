{ pkgs, inputs, ... }:

let
  # androidenv refuses to build until the SDK license is accepted in the nixpkgs config.
  androidPkgs = (import inputs.nixpkgs {
    system = pkgs.stdenv.system;
    config = {
      allowUnfree = true;
      android_sdk.accept_license = true;
    };
  }).androidenv.composeAndroidPackages {
    platformVersions = [ "35" ];
    # 34.0.0 is AGP 8.7's default; 35.0.0 has apksigner/apkanalyzer matching the release workflow.
    buildToolsVersions = [ "34.0.0" "35.0.0" ];
    includeEmulator = false;
    includeSystemImages = false;
    includeNDK = false;
    includeSources = false;
  };
  sdk = "${androidPkgs.androidsdk}/libexec/android-sdk";
in
{
  env.DEVSHELL_NAME = "jarvis";
  env.ANDROID_HOME = sdk;
  env.ANDROID_SDK_ROOT = sdk;

  languages.java = {
    enable = true;
    jdk.package = pkgs.jdk21;
  };

  packages = [ androidPkgs.androidsdk ];
}
