import launcherLogo from "../assets/launcher-logo.png";

export function BrandMark() {
  return (
    <div className="brand">
      <img src={launcherLogo} alt="RE:CREATED Launcher" width={80} height={80} />
    </div>
  );
}
