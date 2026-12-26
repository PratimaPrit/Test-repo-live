package com.tomato.payment;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
@Controller
public class CheckoutController {
 @GetMapping("/checkout") String index(){return "forward:/checkout/index.html";}
 @RequestMapping(value="/checkout/return",method={RequestMethod.GET,RequestMethod.POST},produces="text/html") @ResponseBody String returned(){return "<!doctype html><html lang='en'><title>Tomato payment</title><h1>Checkout returned</h1><p>Payment confirmation may still be pending. Check the authenticated order API for payment status. Returning to this page does not confirm payment.</p></html>";}
}
