package com.example.inventario_app;

import org.json.JSONException;
import org.json.JSONObject;

public class Material {
    private int id;
    private String nombre;
    private double precio;
    private int cantidad;
    private int stockMinimo;
    private int stockMaximo;
    private String rutaImagen;

    public Material(int id, String nombre, double precio, int cantidad,
                    int stockMinimo, int stockMaximo, String rutaImagen) {
        this.id = id;
        this.nombre = nombre;
        this.precio = Math.max(0.0, precio);
        this.cantidad = Math.max(0, cantidad);
        this.stockMinimo = Math.max(0, stockMinimo);
        this.stockMaximo = Math.max(this.stockMinimo, stockMaximo);
        this.rutaImagen = rutaImagen;
    }

    public int getId() { return id; }
    public void setId(int id) { this.id = id; }

    public String getNombre() { return nombre; }
    public void setNombre(String nombre) { this.nombre = nombre; }

    public double getPrecio() { return precio; }
    public void setPrecio(double precio) { this.precio = Math.max(0.0, precio); }

    public int getCantidad() { return cantidad; }
    public void setCantidad(int cantidad) { this.cantidad = Math.max(0, cantidad); }

    public int getStockMinimo() { return stockMinimo; }
    public void setStockMinimo(int stockMinimo) { this.stockMinimo = Math.max(0, stockMinimo); }

    public int getStockMaximo() { return stockMaximo; }
    public void setStockMaximo(int stockMaximo) { this.stockMaximo = Math.max(0, stockMaximo); }

    public String getRutaImagen() { return rutaImagen; }
    public void setRutaImagen(String rutaImagen) { this.rutaImagen = rutaImagen; }

    public boolean estaAgotado() {
        return cantidad <= 0;
    }

    public boolean estaPorAgotarse() {
        return cantidad > 0 && cantidad <= stockMinimo;
    }

    public boolean estaAgotadoOPorAgotarse() {
        return cantidad <= stockMinimo;
    }

    public int getFaltanteRespectoMaximo() {
        return Math.max(0, stockMaximo - cantidad);
    }

    public boolean faltaRespectoMaximoSinEstarEnMinimo() {
        return cantidad > stockMinimo && cantidad < stockMaximo;
    }

    public double getCostoResurtir() {
        return getFaltanteRespectoMaximo() * precio;
    }

    public JSONObject toJson() throws JSONException {
        JSONObject obj = new JSONObject();
        obj.put("id", id);
        obj.put("nombre", nombre);
        obj.put("precio", precio);
        obj.put("cantidad", cantidad);
        obj.put("stockMinimo", stockMinimo);
        obj.put("stockMaximo", stockMaximo);
        obj.put("rutaImagen", rutaImagen != null ? rutaImagen : "");
        return obj;
    }

    public static Material fromJson(JSONObject obj) throws JSONException {
        int id = obj.optInt("id", 0);
        String nombre = obj.optString("nombre", "");
        double precio = obj.optDouble("precio", 0.0);
        int cantidad = obj.optInt("cantidad", 0);
        int stockMinimo = obj.optInt("stockMinimo", 5);
        int stockMaximo = obj.optInt("stockMaximo", Math.max(stockMinimo * 2, 10));
        String rutaImagen = obj.optString("rutaImagen", "");
        return new Material(id, nombre, precio, cantidad, stockMinimo, stockMaximo, rutaImagen);
    }
}