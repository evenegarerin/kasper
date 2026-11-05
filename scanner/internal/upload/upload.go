// Package upload sends scan payloads to the Kasper backend.
package upload

import (
	"bytes"
	"context"
	"fmt"
	"io"
	"net/http"
	"strings"
	"time"
)

// Timeout bounds the whole request.
const Timeout = 20 * time.Second

var hints = map[int]string{
	http.StatusBadRequest:            "the server rejected the payload as invalid",
	http.StatusUnauthorized:          "the Kasper token is invalid; check `git config kasper.token` or KASPER_TOKEN",
	http.StatusForbidden:             "your git user.email is not a verified email on the token's Kasper account",
	http.StatusRequestEntityTooLarge: "the scan payload exceeds the server's size limit",
	http.StatusTooManyRequests:       "rate limited; try again later",
}

// Post sends body to <baseURL>/api/v1/scans. Any 2xx status is success.
func Post(ctx context.Context, client *http.Client, baseURL, token, userAgent string, body []byte) error {
	if client == nil {
		client = &http.Client{}
	}
	ctx, cancel := context.WithTimeout(ctx, Timeout)
	defer cancel()

	url := strings.TrimRight(baseURL, "/") + "/api/v1/scans"
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, url, bytes.NewReader(body))
	if err != nil {
		return fmt.Errorf("invalid server URL %q: %v", baseURL, err)
	}
	req.Header.Set("Authorization", "Bearer "+token)
	req.Header.Set("Content-Type", "application/json")
	req.Header.Set("User-Agent", userAgent)

	resp, err := client.Do(req)
	if err != nil {
		// Do not echo err verbatim in case a proxy layer includes headers;
		// url.Error only contains method, URL and cause.
		return fmt.Errorf("could not reach %s: %v", url, unwrapURLError(err))
	}
	defer resp.Body.Close()
	_, _ = io.Copy(io.Discard, io.LimitReader(resp.Body, 64<<10))

	if resp.StatusCode >= 200 && resp.StatusCode < 300 {
		return nil
	}
	msg := fmt.Sprintf("server rejected scan: HTTP %d", resp.StatusCode)
	if h, ok := hints[resp.StatusCode]; ok {
		msg += " (" + h + ")"
	}
	return fmt.Errorf("%s", msg)
}

func unwrapURLError(err error) error {
	type unwrapper interface{ Unwrap() error }
	if u, ok := err.(unwrapper); ok && u.Unwrap() != nil {
		return u.Unwrap()
	}
	return err
}
