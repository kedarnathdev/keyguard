# Security Policy

## Reporting a Vulnerability

KeyGuard takes security seriously, especially given its nature as a privacy-focused keyboard application.

### How to Report

If you discover a security vulnerability, please report it privately:

1. **Do NOT open a public issue** on GitHub
2. Email the maintainer directly or use GitHub's private security advisory feature
3. Include:
   - Description of the vulnerability
   - Steps to reproduce
   - Potential impact
   - Suggested fix (if available)

### What to Expect

- **Response Time**: Within 48 hours
- **Updates**: Weekly until resolved
- **Disclosure**: After fix is released, with proper credit (if desired)

## Security Features

KeyGuard is built with security-first principles:

### No Network Access
- **Zero internet permissions** in AndroidManifest.xml
- No data can be transmitted off-device by design
- Privacy is an architectural constraint, not just a promise

### No Data Collection
- No telemetry or analytics
- No crash reporting to third parties
- All user data stays on device

### Secure Input Handling
- Password fields detected and suggestions disabled
- No logging of keystrokes
- No clipboard history stored permanently

### Open Source
- Full source code available for audit
- Reproducible builds possible
- Community review welcome

## Known Security Considerations

### Keyboard Input
**All keyboards can see what you type** - this is inherent to how input methods work. KeyGuard minimizes risk by:
- Not storing input permanently (except learned words, which are optional)
- Not transmitting any data
- Open source code for full transparency

### Learned Words Database
The Room database that stores learned words:
- Stored locally in app's private storage
- No encryption (acceptable for non-sensitive dictionary words)
- Can be cleared by user at any time
- Never transmitted off device

### Recommendation
For maximum privacy:
- Disable "Learn New Words" if you don't want typing patterns stored
- Clear learned words periodically via settings
- Use with password managers for sensitive input

## Security Best Practices

### For Users
1. Only install from official sources (GitHub releases, F-Droid)
2. Verify APK signatures if building from source
3. Review permissions (should be minimal)
4. Report suspicious behavior immediately

### For Contributors
1. Never add network permissions
2. Never add analytics or tracking libraries
3. Always encrypt sensitive data before storage
4. Follow Android security best practices
5. Run security lint checks before submitting PRs

## Security Audit

KeyGuard welcomes security audits from researchers. If you perform an audit:
- Share findings privately first
- Allow reasonable time for fixes before public disclosure
- We'll credit your work in release notes

## Contact

For security concerns:
- GitHub Security Advisories (preferred)
- Issues with `security` label (for non-sensitive matters only)

---

**Remember**: KeyGuard has no internet access. Your typing data cannot leave your device through this app. This is enforced at the OS level through permissions.

Last updated: 2024
