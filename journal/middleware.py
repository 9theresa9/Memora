from django.utils.cache import patch_cache_control


class PrivateResponseMiddleware:
    """Do not let browsers or shared proxies retain private diary responses."""
    def __init__(self, get_response):
        self.get_response = get_response

    def __call__(self, request):
        response = self.get_response(request)
        patch_cache_control(response, private=True, no_store=True, max_age=0)
        response['Pragma'] = 'no-cache'
        response['Content-Security-Policy'] = "default-src 'self'; img-src 'self' blob:; style-src 'self'; script-src 'self'; object-src 'none'; base-uri 'self'; form-action 'self'; frame-ancestors 'none'"
        response['Permissions-Policy'] = 'camera=(), microphone=(), geolocation=()'
        return response
