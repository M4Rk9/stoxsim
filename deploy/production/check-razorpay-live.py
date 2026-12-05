"""Read-only launch check. Run from the deployed Compose directory on the VPS."""
import base64
import http.client
import json
import re
import subprocess
import sys


def main():
    rendered = subprocess.check_output([
        "docker", "compose", "--env-file", ".env", "-f", "compose.yml",
        "config", "--format", "json",
    ])
    env = json.loads(rendered)["services"]["backend"]["environment"]
    key = env.get("STOXSIM_BILLING_LIVE_KEY_ID", "")
    secret = env.get("STOXSIM_BILLING_LIVE_KEY_SECRET", "")
    webhook = env.get("STOXSIM_BILLING_LIVE_WEBHOOK_SECRET", "")
    if not re.fullmatch(r"rzp_live_[A-Za-z0-9]+", key) or not secret:
        sys.exit("Configure the live Razorpay key pair.")
    if len(webhook) < 32 or webhook in (secret, env.get("STOXSIM_BILLING_TEST_WEBHOOK_SECRET")):
        sys.exit("Configure an independent live webhook secret of at least 32 characters.")
    auth = base64.b64encode(f"{key}:{secret}".encode()).decode()
    for tier, amount in (("PLUS", 19900), ("PRO", 49900)):
        plan = env.get(f"STOXSIM_BILLING_LIVE_{tier}_PLAN", "")
        if not re.fullmatch(r"plan_[A-Za-z0-9]+", plan):
            sys.exit(f"{tier}: configure the live plan ID.")
        conn = http.client.HTTPSConnection("api.razorpay.com", timeout=15)
        try:
            conn.request("GET", "/v1/plans/" + plan, headers={"Authorization": "Basic " + auth})
            response = conn.getresponse()
            if response.status != 200:
                sys.exit(f"{tier}: plan lookup returned HTTP {response.status}. Check the live key pair and plan in the same merchant account.")
            data = json.loads(response.read())
        finally:
            conn.close()
        item = data.get("item", {})
        if (data.get("id"), data.get("period"), data.get("interval"), item.get("currency"), item.get("amount")) != (plan, "monthly", 1, "INR", amount):
            sys.exit(f"{tier}: plan does not match the monthly INR catalog.")
        print(f"{tier}: verified INR {amount // 100}/month")


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, KeyError, http.client.HTTPException, subprocess.SubprocessError):
        sys.exit("Unable to read the production Compose configuration or reach the live plan API.")
