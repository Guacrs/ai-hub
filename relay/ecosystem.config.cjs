// pm2 example. The token is NOT in this file.
//
//   mkdir -p ~/.config/ai-hub
//   umask 077
//   openssl rand -hex 24 > ~/.config/ai-hub/relay.token
//   # Edit cwd and PATH, then from a login shell:
//   pm2 start relay/ecosystem.config.cjs
//   pm2 save
//
// pm2 itself is optional and is not required to run the relay.

const home = process.env.HOME;

module.exports = {
  apps: [
    {
      name: "ai-hub-relay",
      script: "relay/relay.py",
      interpreter: "python3",
      cwd: `${home}/ai-hub`,
      env: {
        RELAY_BIND: "100.80.50.31",
        RELAY_PORT: "8787",
        RELAY_TOKEN_FILE: `${home}/.config/ai-hub/relay.token`,
        RELAY_TIMEOUT: "180",
        PATH: `${home}/.grok/bin:${home}/.local/bin:${home}/.npm-global/bin:/usr/local/bin:/usr/bin:/bin`,
      },
    },
  ],
};
